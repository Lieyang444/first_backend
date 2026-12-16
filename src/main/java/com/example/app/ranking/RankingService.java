package com.example.app.ranking;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * add-homepage-data-aggregation（D-9/D-10）：榜单查询编排——自然榜候选（SQL，每请求恰一次）→
 * 生效推荐位（仓储）→ {@link RankingOverlay} 单一覆盖实现 → 具名视图列表，整体被 TTL 缓存
 * 包住（HIT 路径零 DB——{@code CacheHitNoDbTest} 锁）。
 *
 * <p><b>本类此前那段"响应 JSON 必须手工组装"的理由已被 add-typed-controller-responses 推翻，
 * 按 design D-2 的裁决改写至此，不留已被证伪的措辞</b>。原文给的是三条：字段名是 snake_case 契约、
 * {@code spot_id}/{@code post_id} 按契约为字符串、hot-posts 半数字段是 D-7 占位列的回退常量，
 * 因此"没有可直接序列化的自然形状"。逐条看它们其实都不构成不能建 DTO 的理由：snake_case 是
 * 逐字段 {@code @JsonProperty} 一行一个的事（且 {@code views_7d} 这种带数字边界的键<b>只有</b>逐字段
 * 钉得住，命名策略推不出来，见 {@link RankingViews} 类注）；"id 用字符串承载"就是 DTO 组件声明成
 * {@code String} 并在映射点 {@code String.valueOf}；D-7 的占位回退常量更与形状无关，写死在构造点即可。
 * 手工 {@code LinkedHashMap} 真正的代价是<b>键集合没有任何编译期产物保证</b>——改造前多 put 一个键、
 * 少 put 一个键、把 {@code views_7d} 拼成 {@code views7d}，全仓没有一处会红（§1.4 实测登记）。
 *
 * <p>缓存里现在装的是视图列表而不是响应体文本（D-2，理由与"否决缓存预序列化体"的跨版本静默丢字段
 * 论证见 {@link RankingCache} 类注）；序列化因此从本类挪到 MVC 的消息转换器，本类不再持有
 * {@code ObjectMapper}。
 */
@Service
class RankingService {

    /**
     * 榜单响应体 + 缓存命中标记（控制器据此写 X-Cache 头）。
     *
     * <p>带类型参数是因为两榜的载荷形状不同：{@code topSpots} 给 {@code RankedBody<TopSpotItem>}、
     * {@code hotPosts} 给 {@code RankedBody<HotPostItem>}，而 {@code RankingCache} 的受检读需要一个
     * 运行时 {@code Class<T>}（类型擦除后 {@code items} 的 {@code getClass()} 帮不上忙）。
     */
    record RankedBody<T>(List<T> items, boolean cacheHit) {}

    private final RankingQueryRepository queries;
    private final RecommendSlotRepository slots;
    private final RankingCache cache;
    private final AlertPort alerts;
    private final Clock clock;
    private final ZoneId zone;

    RankingService(RankingQueryRepository queries, RecommendSlotRepository slots, RankingCache cache,
                   AlertPort alerts, Clock clock, ZoneId zone) {
        this.queries = queries;
        this.slots = slots;
        this.cache = cache;
        this.alerts = alerts;
        this.clock = clock;
        this.zone = zone;
    }

    /**
     * 景点榜。构造点的实参序就是 wire 键序（{@link RankingViews.TopSpotItem} 的组件声明序照的是改造前
     * {@code LinkedHashMap} 的插入序）；{@code rank} 取 {@code items.size() + 1} 而不是
     * {@code r.rank()}，因为覆盖算法给的位次与列表下标在这一层恒等，改前改后同一个表达式，wire 由
     * {@code RankingWireGoldenTest} 逐字节锁。
     */
    RankedBody<RankingViews.TopSpotItem> topSpots(int limit) {
        return cached("home_top_spots:" + limit, RankingViews.TopSpotItem.class, () -> {
            List<RankingQueryRepository.SpotRow> rows =
                    queries.spotCandidates(LocalDate.now(clock.withZone(zone)));
            List<RankingViews.TopSpotItem> items = new ArrayList<>();
            for (RankingOverlay.Ranked r : rank(rows.stream().map(RankingQueryRepository.SpotRow::spotId).toList(),
                    "home_top_spots", "spot", limit)) {
                RankingQueryRepository.SpotRow row = rows.stream()
                        .filter(c -> c.spotId() == r.entityId()).findFirst().orElseThrow();
                items.add(new RankingViews.TopSpotItem(String.valueOf(row.spotId()), row.title(),
                        row.coverUrl(), row.views7d(), items.size() + 1, r.source()));
            }
            return items;
        });
    }

    /**
     * 热帖榜。{@code post_type} 恒 {@code discussion}、{@code tags} 恒空、{@code author.nickname} 恒
     * {@code null} 是 design D-7 的占位回退（作者/内容域接管前无来源），三处字面值由
     * {@code RankingWireGoldenTest.hotPostsFallbackConstantsAreLocked} 锁住——将来接真值时那条会红，
     * 是设计好的提醒而不是回归。
     */
    RankedBody<RankingViews.HotPostItem> hotPosts(int limit) {
        return cached("home_hot_posts:" + limit, RankingViews.HotPostItem.class, () -> {
            List<RankingQueryRepository.PostRow> rows = queries.postCandidates();
            List<RankingViews.HotPostItem> items = new ArrayList<>();
            for (RankingOverlay.Ranked r : rank(rows.stream().map(RankingQueryRepository.PostRow::postId).toList(),
                    "home_hot_posts", "post", limit)) {
                RankingQueryRepository.PostRow row = rows.stream()
                        .filter(c -> c.postId() == r.entityId()).findFirst().orElseThrow();
                items.add(new RankingViews.HotPostItem(String.valueOf(row.postId()), row.title(),
                        row.replyCount(), items.size() + 1, r.source(),
                        // D-7 占位列回退：作者/类型/标签/末响时间归未来内容域单元，此处给契约稳定回退值
                        new RankingViews.HotPostAuthor(null), "discussion", List.of(),
                        row.publishedAt().toString()));
            }
            return items;
        });
    }

    /**
     * 缓存管线 + 故障穿透（D-4/D-5）：读失败视缓存整体不可用并跳过本轮写回——一次请求至多一条
     * cache_error 打点。
     *
     * <p>{@code type} 一路传到 {@link RankingCache#get(String, Class)}：{@code items} 的运行时类型在
     * 擦除后看不见，只有调用点知道该榜是哪种视图，所以类型必须由 {@link #topSpots}/{@link #hotPosts}
     * 显式交进来。读侧抛出的类型不符异常走的正是这里已有的 {@code catch (RuntimeException)}，
     * 因此"缓存里躺着别的类型的列表"这一新故障形态<b>没有</b>新增一条错误路径，也不改变
     * {@code cache_error} 的打点次数（{@code CacheAndAlertTest} 的 {@code times(1)} 断言不变）。
     */
    private <T> RankedBody<T> cached(String key, Class<T> type, Supplier<List<T>> build) {
        boolean cacheDown = false;
        try {
            var hit = cache.get(key, type);
            if (hit.isPresent()) {
                return new RankedBody<>(hit.get(), true);
            }
        } catch (RuntimeException e) {
            cacheDown = true;
            alerts.cacheError("get " + key + ": " + e);
        }
        List<T> items = build.get();
        if (!cacheDown) {
            try {
                cache.put(key, items);
            } catch (RuntimeException e) {
                alerts.cacheError("put " + key + ": " + e);
            }
        }
        return new RankedBody<>(items, false);
    }

    /** 自然榜 id 序 → 实体宇宙 + 生效钉位（同 slotKey ∧ item_type 分型）→ 覆盖算法。 */
    private List<RankingOverlay.Ranked> rank(List<Long> autoIds, String slotKey, String itemType, int limit) {
        Set<Long> known = new HashSet<>(autoIds);
        List<RankingOverlay.Placement> placements = slots
                .findEffective("home", slotKey, clock.instant()).stream()
                .filter(s -> s.itemType().equals(itemType))
                .map(s -> new RankingOverlay.Placement(s.id(), s.position(), s.itemId()))
                .toList();
        return RankingOverlay.rank(autoIds, placements, known, limit, alerts);
    }
}
