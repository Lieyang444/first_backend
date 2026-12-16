package com.example.app.ranking;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * add-homepage-data-aggregation（D-6）：推荐位管理写路径。手写校验（task 包惯例，不引
 * Bean Validation）——错误码是契约封闭枚举，注解式映射反而绕。全部校验先于写入且写路径
 * 是单条 DML，"失败零半成品行"天然成立（design D-6 单事务要求的等价简化）。
 * 任何成功写入（POST/PUT/PATCH/DELETE）都失效榜单缓存——spec「写后 5s 内可见」。
 *
 * <p>四条出参在 add-typed-controller-responses §6.2 之前是 {@code String}：本类自己往
 * {@code LinkedHashMap} 里按十键顺序 {@code put}、再 {@code mapper.writeValueAsString}，所以本类当时
 * 同时持有"写入编排"和"对外形状"两件事，键序与键集合没有任何编译期产物保证。现在形状在
 * {@link RankingViews.RecommendSlotView}（其声明序就是表列序），序列化交给 MVC 的消息转换器，
 * 本类因此不再持有 {@code ObjectMapper}；入参侧的三个 {@code JsonNode} 未动（proposal Out of Scope 第 1 条）。
 */
@Service
class RecommendAdminService {

    private static final List<String> SLOT_KEYS = List.of("home_top_spots", "home_hot_posts");
    private static final List<String> ITEM_TYPES = List.of("spot", "post");

    private final RecommendSlotRepository slots;
    private final RankingCache cache;

    RecommendAdminService(RecommendSlotRepository slots, RankingCache cache) {
        this.slots = slots;
        this.cache = cache;
    }

    /** POST：校验全量 → insert → 回读（updated_at 取库默认值，不自行造时间）。 */
    RankingViews.RecommendSlotView create(JsonNode body) {
        long id = slots.insert(validate(fullFrom(body, null)));
        cache.invalidateAll();
        return RankingViews.RecommendSlotView.from(load(id));
    }

    /** GET 列表：page 过滤，id 升序（管理台稳定分页序）。 */
    List<RankingViews.RecommendSlotView> list(String page) {
        List<RankingViews.RecommendSlotView> views = new ArrayList<>();
        for (RecommendSlot slot : slots.findByPage(page)) {
            views.add(RankingViews.RecommendSlotView.from(slot));
        }
        return views;
    }

    /** PUT：全量替换（校验同 POST），PATCH 语义走 {@link #patch}。 */
    RankingViews.RecommendSlotView replace(long id, JsonNode body) {
        RecommendSlot current = load(id);
        RecommendSlot next = validate(fullFrom(body, id));
        slots.update(next);
        cache.invalidateAll();
        return RankingViews.RecommendSlotView.from(load(current.id()));
    }

    /**
     * PATCH：以现值为底合并 supplied 字段后过同一套全量校验——"局部更新产生非法组合"
     * （如把 start_at 改到 end_at 之后）也被同一码点拦住，无需单独一套 PATCH 规则。
     */
    RankingViews.RecommendSlotView patch(long id, JsonNode body) {
        RecommendSlot current = load(id);
        RecommendSlot merged = new RecommendSlot(
                id,
                body.has("page") ? text(body, "page") : current.page(),
                body.has("slot_key") ? text(body, "slot_key") : current.slotKey(),
                body.has("item_type") ? text(body, "item_type") : current.itemType(),
                body.has("item_id") ? body.get("item_id").asLong() : current.itemId(),
                body.has("position") ? body.get("position").asInt() : current.position(),
                body.has("start_at") ? parseInstant(body, "start_at") : current.startAt(),
                body.has("end_at") ? parseInstant(body, "end_at") : current.endAt(),
                body.has("enabled") ? body.get("enabled").asBoolean() : current.enabled(),
                current.updatedAt());
        slots.update(validate(merged));
        cache.invalidateAll();
        return RankingViews.RecommendSlotView.from(load(id));
    }

    /** DELETE：404 语义先行（不存在不得静默成功）。 */
    void delete(long id) {
        load(id);
        slots.deleteById(id);
        cache.invalidateAll();
    }

    private RecommendSlot load(long id) {
        return slots.findById(id).orElseThrow(() -> new SlotNotFoundException(id));
    }

    // ---------- 校验（顺序即优先级；每个契约码唯一触发点） ----------

    private RecommendSlot validate(RecommendSlot slot) {
        if (slot.position() < HomeController.LIMIT_MIN || slot.position() > HomeController.LIMIT_MAX) {
            throw new RankingFieldException("INVALID_POSITION",
                    "position 必须在 " + HomeController.LIMIT_MIN + ".." + HomeController.LIMIT_MAX + "，收到：" + slot.position());
        }
        if (!slot.startAt().isBefore(slot.endAt())) {
            throw new RankingFieldException("INVALID_TIME_WINDOW",
                    "要求 start_at < end_at，收到 " + slot.startAt() + " / " + slot.endAt());
        }
        if (!SLOT_KEYS.contains(slot.slotKey())) {
            throw new RankingFieldException("INVALID_SLOT_KEY", "slot_key 必须属于 " + SLOT_KEYS + "，收到：" + slot.slotKey());
        }
        if (!ITEM_TYPES.contains(slot.itemType()) || !slots.itemExists(slot.itemType(), slot.itemId())) {
            throw new RankingFieldException("ITEM_NOT_FOUND",
                    "item_type=" + slot.itemType() + " 的实体不存在：item_id=" + slot.itemId());
        }
        return slot;
    }

    // ---------- 解析（缺字段归到对应校验码的 detail，杜绝静默默值） ----------

    private static RecommendSlot fullFrom(JsonNode body, Long id) {
        return new RecommendSlot(
                id,
                text(body, "page") == null ? "home" : text(body, "page"),
                text(body, "slot_key"),
                text(body, "item_type"),
                body.has("item_id") ? body.get("item_id").asLong() : -1,
                body.has("position") ? body.get("position").asInt() : 0,
                parseInstant(body, "start_at"),
                parseInstant(body, "end_at"),
                !body.has("enabled") || body.get("enabled").asBoolean(),
                null);
    }

    private static String text(JsonNode body, String field) {
        JsonNode node = body.get(field);
        return node == null || !node.isString() ? null : node.asString();
    }

    private static Instant parseInstant(JsonNode body, String field) {
        String raw = text(body, field);
        if (raw == null) {
            throw new RankingFieldException("INVALID_TIME_WINDOW", field + " 必填且须为 ISO8601 UTC 字符串");
        }
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException e) {
            throw new RankingFieldException("INVALID_TIME_WINDOW", field + " 不是合法 ISO8601：" + raw);
        }
    }

    // ---------- 视图 ----------
    //
    // 这里原来是 view()/viewMap()：一个 LinkedHashMap 十次 put 加一次 writeValueAsString，
    // put 的顺序就是线上键序、却没有任何东西锁着它（§1.2 建锁之前，改一行顺序全仓不红）。
    // 形状现在整体住在 RankingViews.RecommendSlotView，本类只调它的 from()。
}
