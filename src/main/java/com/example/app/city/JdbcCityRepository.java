package com.example.app.city;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link CityRepository} 的 JdbcTemplate 实现：手写 SQL + 手写 {@link RowMapper}，不引 ORM
 * （ADR-0007；手法逐条对齐 {@code JdbcPostRepository}）。
 *
 * <p>沿用该类的三条纪律：{@code SELECT} 指名列且清单集中在 {@link #COLUMNS}（不用 {@code SELECT *}）、
 * 时间戳走 {@link #instant} 辅助（{@code null} 保持 {@code null}）、{@code *_json} 列的编解码
 * <b>住在本类</b>——"怎么存"是适配器的知识，不该渗进领域对象或 service。
 *
 * <p><b>解码失败一律包 {@link IllegalStateException} 冒 500，不静默降级成空数组。</b>
 * 这条在册裁决（{@code JdbcPostRepository:34-37}）在 city 域比 post 域更承重：三个 JSON 列是
 * {@code NOT NULL DEFAULT ('[]')}，正常情况下读出的一定向来是数组文本，能解不出来的唯一解释是
 * "有人绕过应用往这三列里塞了非 JSON"。把它读成空数组会让城市详情页看起来"没有亮点也没有图集"，
 * 而真实情况是数据被改坏了——后者需要有人去看，前者只会被当成内容稀疏。
 *
 * <p><b>排序与限量都在 SQL 里</b>（{@code ORDER BY slug LIMIT ?}），不在 Java 侧做：
 * V6 的 {@code idx_cities_category (category, slug)} 就是为"等值过滤 + 从索引直接有序读出"
 * 这一条读路径建的，挪到内存里排序等于一边付着索引的写开销一边不用它。
 */
class JdbcCityRepository implements CityRepository {

    /** V6 的二十列，声明序与 {@link City} 的组件序逐字对应。 */
    private static final String COLUMNS = "id, slug, name, name_en, category, summary, province,"
            + " latitude, longitude, timezone, description, highlights_json, cover_url,"
            + " gallery_json, video_url, best_season, transport_note, tips_json, created_at,"
            + " updated_at";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /**
     * 行映射。{@code category} 用 {@link CityCategory#fromWire}：库里有表外值（DDL 无 CHECK，
     * 唯一可能是绕过应用的写入）就在这里抛 {@link IllegalArgumentException} 冒 500，
     * 与 JSON 解码失败同一个失效方向。
     */
    private final RowMapper<City> mapper = (ResultSet rs, int n) -> new City(
            rs.getLong("id"),
            rs.getString("slug"),
            rs.getString("name"),
            rs.getString("name_en"),
            CityCategory.fromWire(rs.getString("category")),
            rs.getString("summary"),
            rs.getString("province"),
            nullableDouble(rs, "latitude"),
            nullableDouble(rs, "longitude"),
            rs.getString("timezone"),
            rs.getString("description"),
            readStringList(rs.getString("highlights_json"), "highlights_json"),
            rs.getString("cover_url"),
            readStringList(rs.getString("gallery_json"), "gallery_json"),
            rs.getString("video_url"),
            rs.getString("best_season"),
            rs.getString("transport_note"),
            readStringList(rs.getString("tips_json"), "tips_json"),
            instant(rs, "created_at"),
            instant(rs, "updated_at"));

    JdbcCityRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public List<City> list(String category, int limit) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT ").append(COLUMNS).append(" FROM cities");
        if (category != null) {
            // 参数原文已在 CityService 换不进枚举时判 422，这里拿到的必是枚举持有的常量拼写，
            // 所以拼的是值而不是列名，不存在注入面。
            sql.append(" WHERE category = ?");
            args.add(category);
        }
        // ORDER BY slug 是契约承诺（列表按 slug 升序），不是"顺便"；LIMIT ? 两库通用。
        sql.append(" ORDER BY slug LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(), mapper, args.toArray());
    }

    @Override
    public Optional<City> findBySlug(String slug) {
        return Optional.ofNullable(DataAccessUtils.singleResult(
                jdbc.query("SELECT " + COLUMNS + " FROM cities WHERE slug = ?", mapper, slug)));
    }

    @Override
    public void deleteAll() {
        jdbc.update("DELETE FROM cities");
    }

    /**
     * 库内 JSON 数组文本 → 字符串列表。{@code null}/空白读成空数组（列是 {@code NOT NULL}，
     * 空白只可能是历史脏数据，而"没有内容"与"内容坏了"要分开：前者安静、后者必须响）。
     */
    private List<String> readStringList(String raw, String column) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = json.readValue(raw, new TypeReference<List<String>>() {
            });
            return parsed == null ? List.of() : parsed;
        } catch (RuntimeException unusable) {
            throw new IllegalStateException("cities." + column + " is not a JSON string array: " + raw,
                    unusable);
        }
    }

    /** {@code DECIMAL(9,6)} → {@link Double}；<b>NULL 保持 NULL</b>，不能读成 0.0。 */
    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? null : value.doubleValue();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
