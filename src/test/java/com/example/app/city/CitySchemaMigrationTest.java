package com.example.app.city;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/**
 * V6 迁移的实测探针（change: add-city-module）：城市域建表后，列清单、两个索引、
 * 三个 JSON 列的默认值语义与两条时间戳纪律必须在 H2 {@code MODE=MySQL} 下真跑成立。
 *
 * <p>手法沿用 {@code PostSchemaMigrationTest}：不静态断言脚本文本，而是真建真写真读
 * （「同一脚本两库皆可执行」的纪律只有执行才能证伪）。清理按主键逐条删，不 {@code DELETE FROM}
 * 全表——内嵌库跨测试类共享，一把清会把别的域的夹具一起清掉。
 *
 * <p>本类最承重的三条：① 重复 slug 必须由 {@code uk_cities_slug} 判红（唯一索引是唯一真防线，
 * database-conventions §3）；② 三个 {@code *_json} 列最小插入读回 {@code "[]"}——写侧缺席时
 * 读侧仍出数组的前提就在这条默认值上；③ {@code category} 无 CHECK，DDL 收表外值，
 * 封闭性归应用层（两库报错文本不一致的在册裁决）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CitySchemaMigrationTest {

    static final String TABLE = "cities";

    /** V6 属性总表的 20 列，顺序即 DDL 声明序（基础→地理→文化→媒体→实用→公共）。 */
    static final String[] ALL_COLUMNS = {"id", "slug", "name", "name_en", "category", "summary",
            "province", "latitude", "longitude", "timezone", "description", "highlights_json",
            "cover_url", "gallery_json", "video_url", "best_season", "transport_note", "tips_json",
            "created_at", "updated_at"};

    @Autowired
    JdbcTemplate jdbc;

    private final List<Long> inserted = new ArrayList<>();

    @AfterEach
    void removeOwnRows() {
        inserted.forEach(id -> jdbc.update("DELETE FROM cities WHERE id = ?", id));
        inserted.clear();
    }

    /** 只写三列的最小行——「写侧缺席」的现状形状；created_at/updated_at 与三个 JSON 列走默认值。 */
    private long insertMinimalRow(String slug, String category) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement(
                    "INSERT INTO cities (slug, name, category) VALUES (?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, slug);
            ps.setString(2, "测试城市·" + slug);
            ps.setString(3, category);
            return ps;
        }, keys);
        long id = keys.getKey().longValue();
        inserted.add(id);
        return id;
    }

    @Test
    void v6CreatesAllTwentyColumns() {
        for (String column : ALL_COLUMNS) {
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.columns "
                            + "WHERE LOWER(table_name) = ? AND LOWER(column_name) = ?",
                    Integer.class, TABLE, column))
                    .as("V6 应建列 %s", column)
                    .isEqualTo(1);
        }
    }

    @Test
    void bothIndexesExist() {
        // uk_cities_slug 是唯一真防线（下面单独实测）；idx_cities_category 支撑
        // 「WHERE category = ? ORDER BY slug」这条列表读路径，缺了它数据量起来就是全表扫。
        for (String index : new String[] {"uk_cities_slug", "idx_cities_category"}) {
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.indexes "
                            + "WHERE LOWER(table_name) = ? AND LOWER(index_name) = ?",
                    Integer.class, TABLE, index))
                    .as("索引 %s 应由 V6 建成", index)
                    .isEqualTo(1);
        }
    }

    @Test
    void duplicateSlugIsRejectedByTheUniqueIndex() {
        insertMinimalRow("hangzhou", "historic");

        assertThatThrownBy(() -> insertMinimalRow("hangzhou", "modern"))
                .as("slug 唯一性只由 uk_cities_slug 裁决，先查后插不算防线")
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void jsonColumnsDefaultToEmptyArray_whenWriterOmitsThem() {
        long id = insertMinimalRow("suzhou", "historic");

        for (String column : new String[] {"highlights_json", "gallery_json", "tips_json"}) {
            assertThat(jdbc.queryForObject("SELECT " + column + " FROM cities WHERE id = ?",
                    String.class, id))
                    .as("%s 未显式写入必须读回 []，读侧「恒出数组」的前提在默认值上", column)
                    .isEqualTo("[]");
        }
    }

    @Test
    void categoryColumnHasNoCheckConstraint_soDdlStaysTwoDatabaseNeutral() {
        // 封闭枚举由应用层守（CityCategory.fromWire），DDL 不收——V1/V2/V3 无 CHECK 先例，
        // 两库报错文本还不一致。这条断言的意义是「别顺手加 CHECK」。
        long id = insertMinimalRow("somewhere", "not_a_category");

        assertThatCode(() -> jdbc.update("UPDATE cities SET category = ? WHERE id = ?",
                "also_not_a_category", id))
                .as("DDL 层应接受表外分类，由应用读取时暴露它")
                .doesNotThrowAnyException();
    }

    @Test
    void coordinatesRoundTripToSixDecimalPlaces() {
        // DECIMAL(9,6)：小数 6 位约 0.11 米，是「地图标点」够用且两库通用的精度档位。
        long id = insertMinimalRow("yangzhou", "nature");
        jdbc.update("UPDATE cities SET latitude = ?, longitude = ? WHERE id = ?",
                new BigDecimal("32.394209"), new BigDecimal("119.412876"), id);

        assertThat(jdbc.queryForObject("SELECT latitude FROM cities WHERE id = ?",
                BigDecimal.class, id))
                .isEqualByComparingTo("32.394209");
        assertThat(jdbc.queryForObject("SELECT longitude FROM cities WHERE id = ?",
                BigDecimal.class, id))
                .isEqualByComparingTo("119.412876");
    }

    @Test
    void timestampColumnsRoundTripMillisecondPrecision() {
        long id = insertMinimalRow("chengdu", "food");
        Instant moment = Instant.parse("2026-02-03T04:05:06.789Z");
        jdbc.update("UPDATE cities SET updated_at = ? WHERE id = ?", Timestamp.from(moment), id);

        assertThat(jdbc.queryForObject("SELECT updated_at FROM cities WHERE id = ?",
                Timestamp.class, id).toInstant())
                .as("DATETIME(3) 毫秒往返（V1 列出的兼容性实测点）")
                .isEqualTo(moment);
        assertThat(jdbc.queryForObject("SELECT created_at FROM cities WHERE id = ?",
                Timestamp.class, id))
                .as("created_at 由 DDL 默认值产生，必须非空可回读")
                .isNotNull();
    }

    @Test
    void updatedAtIsNotMaintainedByTheDatabase() {
        // 约定（V5 头注同口径）：updated_at 由写路径显式传入，不靠 ON UPDATE 子句。
        // 诚实标注强度：H2 不实现 ON UPDATE，本条在 H2 下只防「误加库侧写法之外的回退」。
        long id = insertMinimalRow("xian", "historic");
        Timestamp before = jdbc.queryForObject("SELECT updated_at FROM cities WHERE id = ?",
                Timestamp.class, id);

        jdbc.update("UPDATE cities SET summary = ? WHERE id = ?", "改了摘要但没带 updated_at", id);

        assertThat(jdbc.queryForObject("SELECT updated_at FROM cities WHERE id = ?",
                Timestamp.class, id))
                .as("不带 updated_at 的 UPDATE 不该把它顶晚")
                .isEqualTo(before);
    }
}
