package com.example.app.city;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/**
 * city 测试的行夹具（change: add-city-module）：三个测试类共用的<b>唯一</b>写入口。
 *
 * <p><b>为什么夹具自己写 SQL 而不走仓储</b>：本单元只交付读侧，{@link CityRepository} 端口
 * 刻意没有 {@code insert}（写侧另立变更，见 {@code V6__city_module.sql} 头注的在册范围决定）。
 * 端口没有的方法不能为了测试方便加进生产端口——那会让"本能力不含写面"这条 spec 断言
 * （"全仓不因本变更出现景点端点/写端点"）在形状上先失守。数据由 SQL 维护与 V1 占位表同现状。
 *
 * <p>清理一律按主键逐条删（{@link #removeAll}），MUST NOT 全表 {@code DELETE FROM}：
 * 内嵌库跨测试类共享，一把清会连别的测试类的夹具一起清掉（{@code CitySchemaMigrationTest} 同口径）。
 */
final class CityRows {

    /** 三条图集 URL 的行数就是 {@code spec} 里「{@code gallery_json} 存有三条 URL」那条 Scenario 的形状。 */
    static final List<String> GALLERY_URLS =
            List.of("https://cdn.example.com/g1.png", "https://cdn.example.com/g2.png",
                    "https://cdn.example.com/g3.png");

    private CityRows() {
    }

    /**
     * 只写 {@code slug}/{@code name}/{@code category} 三列，其余留位：三个 {@code *_json} 列走 DDL
     * 默认值（读回 {@code []}）、可空列为 NULL。给「无封面城市仍输出该键」与
     * 「数组列缺席也恒出空数组」两类断言用。
     */
    static long insertMinimal(JdbcTemplate jdbc, String slug, String category) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("INSERT INTO cities (slug, name, category)"
                    + " VALUES (?, ?, ?)", new String[] {"id"});
            ps.setString(1, slug);
            ps.setString(2, "城市·" + slug);
            ps.setString(3, category);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }

    /**
     * 十九列全部写满，值由 {@code slug} 派生（同一 slug 两次调用得到逐字相同的行，断言可写常量）。
     * 经纬度取 {@code 30.123456/120.123456}：小数 6 位是 {@code DECIMAL(9,6)} 的满量程档位，
     * 写不满就测不出精度截断。
     */
    static long insertFull(JdbcTemplate jdbc, String slug, String category) {
        return insert(jdbc, slug, "城市·" + slug, slug.toUpperCase(), category, slug + " 的一句话摘要",
                "测试省", new BigDecimal("30.123456"), new BigDecimal("120.123456"), "Asia/Shanghai",
                slug + " 的长文文化描述", "[\"亮点一\",\"亮点二\"]",
                "https://cdn.example.com/" + slug + "-cover.png",
                "[\"https://cdn.example.com/g1.png\",\"https://cdn.example.com/g2.png\","
                        + "\"https://cdn.example.com/g3.png\"]",
                "https://cdn.example.com/" + slug + ".mp4", "春季", "高铁直达可换乘地铁",
                "[\"旺季需提前预约\"]");
    }

    /** 全列行 + 改一列，给「无封面」「图集为空数组」这类单点变体。列名由代码给出，不受外部输入影响。 */
    static long insertWith(JdbcTemplate jdbc, String slug, String category, String column, Object value) {
        long id = insertFull(jdbc, slug, category);
        jdbc.update("UPDATE cities SET " + column + " = ? WHERE id = ?", value, id);
        return id;
    }

    /** 逐条按主键删；传空清单是合法的空操作。 */
    static void removeAll(JdbcTemplate jdbc, List<Long> ids) {
        ids.forEach(id -> jdbc.update("DELETE FROM cities WHERE id = ?", id));
    }

    private static long insert(JdbcTemplate jdbc, String slug, String name, String nameEn,
                               String category, String summary, String province, BigDecimal latitude,
                               BigDecimal longitude, String timezone, String description,
                               String highlightsJson, String coverUrl, String galleryJson,
                               String videoUrl, String bestSeason, String transportNote,
                               String tipsJson) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement("INSERT INTO cities (slug, name, name_en, category,"
                    + " summary, province, latitude, longitude, timezone, description, highlights_json,"
                    + " cover_url, gallery_json, video_url, best_season, transport_note, tips_json)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, slug);
            ps.setString(2, name);
            ps.setString(3, nameEn);
            ps.setString(4, category);
            ps.setString(5, summary);
            ps.setString(6, province);
            ps.setBigDecimal(7, latitude);
            ps.setBigDecimal(8, longitude);
            ps.setString(9, timezone);
            ps.setString(10, description);
            ps.setString(11, highlightsJson);
            ps.setString(12, coverUrl);
            ps.setString(13, galleryJson);
            ps.setString(14, videoUrl);
            ps.setString(15, bestSeason);
            ps.setString(16, transportNote);
            ps.setString(17, tipsJson);
            return ps;
        }, keys);
        return keys.getKey().longValue();
    }
}
