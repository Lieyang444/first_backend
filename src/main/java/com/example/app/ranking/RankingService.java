package com.example.app.ranking;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * add-homepage-data-aggregation（D-9/D-10）：榜单查询编排——自然榜候选（SQL，每请求恰一次）→
 * 生效推荐位（仓储）→ {@link RankingOverlay} 单一覆盖实现 → JSON 序列化，整体被 TTL 缓存
 * 包住（缓存体即响应体，HIT 路径零 DB——CacheHitNoDbTest 锁）。响应 JSON 手工组装而非
 * 暴露 record：字段名是 snake_case 契约、spot_id/post_id 按契约为字符串、hot-posts 半数字段
 * 是 D-7 占位列的回退常量，没有可直接序列化的自然形状。
 */
@Service
class RankingService {

    /** 榜单响应体 + 缓存命中标记（控制器据此写 X-Cache 头）。 */
    record RankedBody(String json, boolean cacheHit) {}

    private final RankingQueryRepository queries;
    private final RecommendSlotRepository slots;
    private final RankingCache cache;
    private final AlertPort alerts;
    private final Clock clock;
    private final ZoneId zone;
    private final ObjectMapper mapper;

    RankingService(RankingQueryRepository queries, RecommendSlotRepository slots, RankingCache cache,
                   AlertPort alerts, Clock clock, ZoneId zone, ObjectMapper mapper) {
        this.queries = queries;
        this.slots = slots;
        this.cache = cache;
        this.alerts = alerts;
        this.clock = clock;
        this.zone = zone;
        this.mapper = mapper;
    }

    RankedBody topSpots(int limit) {
        return cached("home_top_spots:" + limit, () -> {
            List<RankingQueryRepository.SpotRow> rows =
                    queries.spotCandidates(LocalDate.now(clock.withZone(zone)));
            List<Map<String, Object>> items = new ArrayList<>();
            for (RankingOverlay.Ranked r : rank(rows.stream().map(RankingQueryRepository.SpotRow::spotId).toList(),
                    "home_top_spots", "spot", limit)) {
                RankingQueryRepository.SpotRow row = rows.stream()
                        .filter(c -> c.spotId() == r.entityId()).findFirst().orElseThrow();
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("spot_id", String.valueOf(row.spotId()));
                item.put("title", row.title());
                item.put("cover_url", row.coverUrl());
                item.put("views_7d", row.views7d());
                item.put("rank", items.size() + 1);
                item.put("source", r.source());
                items.add(item);
            }
            return mapper.writeValueAsString(items);
        });
    }

    RankedBody hotPosts(int limit) {
        return cached("home_hot_posts:" + limit, () -> {
            List<RankingQueryRepository.PostRow> rows = queries.postCandidates();
            List<Map<String, Object>> items = new ArrayList<>();
            for (RankingOverlay.Ranked r : rank(rows.stream().map(RankingQueryRepository.PostRow::postId).toList(),
                    "home_hot_posts", "post", limit)) {
                RankingQueryRepository.PostRow row = rows.stream()
                        .filter(c -> c.postId() == r.entityId()).findFirst().orElseThrow();
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("post_id", String.valueOf(row.postId()));
                item.put("title", row.title());
                item.put("reply_count", row.replyCount());
                item.put("rank", items.size() + 1);
                item.put("source", r.source());
                // D-7 占位列回退：作者/类型/标签/末响时间归未来内容域单元，此处给契约稳定回退值
                Map<String, Object> author = new LinkedHashMap<>();
                author.put("nickname", null);
                item.put("author", author);
                item.put("post_type", "discussion");
                item.put("tags", List.of());
                item.put("last_reply_at", row.publishedAt().toString());
                items.add(item);
            }
            return mapper.writeValueAsString(items);
        });
    }

    /** 缓存管线 + 故障穿透（D-4/D-5）：读失败视缓存整体不可用并跳过本轮写回——一次请求至多一条 cache_error 打点。 */
    private RankedBody cached(String key, Supplier<String> build) {
        boolean cacheDown = false;
        try {
            var hit = cache.get(key);
            if (hit.isPresent()) {
                return new RankedBody(hit.get(), true);
            }
        } catch (RuntimeException e) {
            cacheDown = true;
            alerts.cacheError("get " + key + ": " + e);
        }
        String json = build.get();
        if (!cacheDown) {
            try {
                cache.put(key, json);
            } catch (RuntimeException e) {
                alerts.cacheError("put " + key + ": " + e);
            }
        }
        return new RankedBody(json, false);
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
