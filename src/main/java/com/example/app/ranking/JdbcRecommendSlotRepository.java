package com.example.app.ranking;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/**
 * add-homepage-data-aggregation（D-2）：{@link RecommendSlotRepository} 的 JdbcTemplate 实现。
 * DATETIME(3) ↔ Instant 一律经 {@link Timestamp}（H2/MySQL 通用形态）。update 显式刷新
 * updated_at，不依赖 ON UPDATE 子句的方言行为差异；生效判定 start_at &lt;= now &lt; end_at
 * 右开（与占位域表 published_at 无涉）。
 */
class JdbcRecommendSlotRepository implements RecommendSlotRepository {

    private final JdbcTemplate jdbc;

    JdbcRecommendSlotRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static RecommendSlot map(ResultSet rs) throws SQLException {
        return new RecommendSlot(
                rs.getLong("id"),
                rs.getString("page"),
                rs.getString("slot_key"),
                rs.getString("item_type"),
                rs.getLong("item_id"),
                rs.getInt("position"),
                rs.getTimestamp("start_at").toInstant(),
                rs.getTimestamp("end_at").toInstant(),
                rs.getBoolean("enabled"),
                rs.getTimestamp("updated_at").toInstant());
    }

    @Override
    public List<RecommendSlot> findEffective(String page, String slotKey, Instant now) {
        return jdbc.query(
                "SELECT * FROM recommend_slots"
                        + " WHERE page = ? AND slot_key = ? AND enabled = TRUE AND start_at <= ? AND end_at > ?"
                        + " ORDER BY position, id",
                (rs, n) -> map(rs),
                page, slotKey, Timestamp.from(now), Timestamp.from(now));
    }

    @Override
    public List<RecommendSlot> findByPage(String page) {
        return jdbc.query("SELECT * FROM recommend_slots WHERE page = ? ORDER BY id",
                (rs, n) -> map(rs), page);
    }

    @Override
    public Optional<RecommendSlot> findById(long id) {
        return jdbc.query("SELECT * FROM recommend_slots WHERE id = ?", (rs, n) -> map(rs), id)
                .stream().findFirst();
    }

    @Override
    public long insert(RecommendSlot slot) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            // 指名回传列而非 RETURN_GENERATED_KEYS：H2 会把带默认值的列（updated_at）也放进
            // generated keys，KeyHolder.getKey() 遇多键即抛
            var ps = connection.prepareStatement(
                    "INSERT INTO recommend_slots (page, slot_key, item_type, item_id, position, start_at, end_at, enabled)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, slot.page());
            ps.setString(2, slot.slotKey());
            ps.setString(3, slot.itemType());
            ps.setLong(4, slot.itemId());
            ps.setInt(5, slot.position());
            ps.setTimestamp(6, Timestamp.from(slot.startAt()));
            ps.setTimestamp(7, Timestamp.from(slot.endAt()));
            ps.setBoolean(8, slot.enabled());
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    @Override
    public void update(RecommendSlot slot) {
        jdbc.update("UPDATE recommend_slots SET page = ?, slot_key = ?, item_type = ?, item_id = ?,"
                        + " position = ?, start_at = ?, end_at = ?, enabled = ?, updated_at = CURRENT_TIMESTAMP(3)"
                        + " WHERE id = ?",
                slot.page(), slot.slotKey(), slot.itemType(), slot.itemId(), slot.position(),
                Timestamp.from(slot.startAt()), Timestamp.from(slot.endAt()), slot.enabled(), slot.id());
    }

    @Override
    public void deleteById(long id) {
        jdbc.update("DELETE FROM recommend_slots WHERE id = ?", id);
    }

    @Override
    public long count() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM recommend_slots", Long.class);
        return value == null ? 0 : value;
    }

    @Override
    public boolean itemExists(String itemType, long itemId) {
        String table = switch (itemType) {
            case "spot" -> "spot";
            case "post" -> "posts";
            default -> null;
        };
        if (table == null) {
            return false;
        }
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ?", Long.class, itemId);
        return value != null && value > 0;
    }
}
