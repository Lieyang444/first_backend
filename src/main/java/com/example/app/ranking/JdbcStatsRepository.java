package com.example.app.ranking;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * add-homepage-data-aggregation（D-2）：{@link StatsRepository} 的 JdbcTemplate 实现。
 * 聚合 SQL 只做「窗口过滤 + 按实体分组计数」，日界换算在 {@link AggregationService}
 * （时区可测性归服务，SQL 保持方言最简：两库同文可执行，D-1）。
 * stat_date 回传留空——落库日由服务经 delete/insert 的 statDate 参数决定，行本身不携带。
 */
class JdbcStatsRepository implements StatsRepository {

    private final JdbcTemplate jdbc;

    JdbcStatsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<DailyStat> countGuideViewsBetween(Instant from, Instant to) {
        return jdbc.query(
                "SELECT 'guide' AS entity_type, entity_id, COUNT(*) AS views"
                        + " FROM page_view_events"
                        + " WHERE entity_type = 'guide' AND viewed_at >= ? AND viewed_at < ?"
                        + " GROUP BY entity_id",
                (rs, n) -> new DailyStat("guide", rs.getLong("entity_id"), null, rs.getLong("views")),
                Timestamp.from(from), Timestamp.from(to));
    }

    @Override
    public void deleteDay(LocalDate statDate) {
        jdbc.update("DELETE FROM page_view_stats WHERE stat_date = ?", java.sql.Date.valueOf(statDate));
    }

    @Override
    public void insertDay(LocalDate statDate, List<DailyStat> rows) {
        if (rows.isEmpty()) {
            return;
        }
        java.sql.Date day = java.sql.Date.valueOf(statDate);
        jdbc.batchUpdate(
                "INSERT INTO page_view_stats (entity_type, entity_id, stat_date, views) VALUES (?, ?, ?, ?)",
                rows, rows.size(),
                (ps, row) -> {
                    ps.setString(1, row.entityType());
                    ps.setLong(2, row.entityId());
                    ps.setDate(3, day);
                    ps.setLong(4, row.views());
                });
    }

    @Override
    public long count() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM page_view_stats", Long.class);
        return value == null ? 0 : value;
    }
}
