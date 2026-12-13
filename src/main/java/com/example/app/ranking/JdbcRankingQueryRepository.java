package com.example.app.ranking;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * add-homepage-data-aggregation（D-2/D-9）：自然榜候选读。窗口锚点规则在此（spec
 * 「任务失败数据顺延」）：anchor = min(max(stat_date), today-1)，窗口 = [anchor-6, anchor]
 * 闭区间共 7 个聚合日；T 日列因 anchor 封顶天然排除。stats 全空时锚 T-1，全部实体 views=0。
 * 求和形态：spot → guide（可多个）→ stats，SUM 多攻略浏览量（口径锁在 HomeRankingHttpTest）。
 */
class JdbcRankingQueryRepository implements RankingQueryRepository {

    private final JdbcTemplate jdbc;

    JdbcRankingQueryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** max(stat_date)；stats 表无 guide 行时聚合结果为单行 NULL → 返回 null。 */
    private LocalDate maxStatDate() {
        List<java.sql.Date> rows = jdbc.query(
                "SELECT MAX(stat_date) AS max_date FROM page_view_stats WHERE entity_type = 'guide'",
                (ResultSet rs) -> {
                    rs.next(); // ResultSetExtractor 拿到的是未游标化的游标，须自行 next
                    java.sql.Date max = rs.getDate("max_date");
                    return max == null ? List.<java.sql.Date>of() : List.of(max);
                });
        return rows.isEmpty() ? null : rows.get(0).toLocalDate();
    }

    @Override
    public List<SpotRow> spotCandidates(LocalDate today) {
        LocalDate max = maxStatDate();
        LocalDate yesterday = today.minusDays(1);
        LocalDate anchor = (max == null || max.isAfter(yesterday)) ? yesterday : max;
        LocalDate from = anchor.minusDays(6);
        return jdbc.query(
                "SELECT s.id, s.title, s.cover_url, COALESCE(SUM(st.views), 0) AS views_7d"
                        + " FROM spot s"
                        + " LEFT JOIN guide g ON g.spot_id = s.id"
                        + " LEFT JOIN page_view_stats st"
                        + "   ON st.entity_type = 'guide' AND st.entity_id = g.id"
                        + "   AND st.stat_date >= ? AND st.stat_date <= ?"
                        + " GROUP BY s.id, s.title, s.cover_url"
                        + " ORDER BY views_7d DESC, s.id ASC",
                (rs, n) -> new SpotRow(rs.getLong("id"), rs.getString("title"),
                        rs.getString("cover_url"), rs.getLong("views_7d")),
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(anchor));
    }

    @Override
    public List<PostRow> postCandidates() {
        return jdbc.query(
                "SELECT id, title, reply_count, published_at FROM posts ORDER BY reply_count DESC, id ASC",
                (rs, n) -> new PostRow(rs.getLong("id"), rs.getString("title"),
                        rs.getLong("reply_count"), timestamp(rs, "published_at")));
    }

    private static java.time.Instant timestamp(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
