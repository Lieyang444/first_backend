package com.example.app.city;

import java.time.Instant;
import java.util.List;

/**
 * 城市<b>领域对象</b>（change: add-city-module）：{@code cities} 表一行的完整形状，
 * 组件序即 V6 的列声明序（基础 → 地理 → 文化 → 媒体 → 实用 → 公共）。
 *
 * <p><b>它是领域对象，不是出参</b>：对外形状在 {@link CityViews}（六键摘要 / 十九键详情）。
 * 本类同时进了 {@code ResponseSurfaceArchitectureTest} 的 {@code FORBIDDEN} 清单——
 * 一个新域最容易犯的正是"直接把领域 record 当出参"（{@code Task} 当年就是这么进去的，
 * 事后才由 add-typed-controller-responses 结算），所以这一对是先登记把账堵在门口，不是补账。
 *
 * <p><b>为什么领域侧要有 {@code id}</b>：spec「关联锚点」那条 Requirement 写明未来景点域
 * {@code attractions.city_id} 以本表 {@code id} 为引用目标（值域）、{@code slug} 为公开定位符。
 * 领域对象没有 {@code id}，跨域存在性校验就无从写起。它同时是 {@link CityViews} 里
 * 唯一<b>不</b>对外的字段：对外标识是 slug，自增主键不出门。
 *
 * <p><b>经纬度用 {@link Double} 而不是 {@code BigDecimal}</b>：库内是 {@code DECIMAL(9,6)}
 * （存的时候锁死小数位），领域侧它只被地图标点消费，契约也声明 {@code type: number}；
 * 用 {@code BigDecimal} 会让序列化吐出带定标的小数字符串形状并把这个决定永久焊进 wire。
 * 转换发生在 {@link JdbcCityRepository}，那里 NULL 必须保持 NULL（"没有坐标"与"坐标是 0"
 * 对地图是两个意思）。
 *
 * <p>{@code highlights}/{@code gallery}/{@code tips} 在领域侧是 {@code List<String>}：
 * "库里怎么存"（{@code *_json} TEXT）是 {@link JdbcCityRepository} 的知识，不渗进领域对象。
 */
public record City(long id,
                   String slug,
                   String name,
                   String nameEn,
                   CityCategory category,
                   String summary,
                   String province,
                   Double latitude,
                   Double longitude,
                   String timezone,
                   String description,
                   List<String> highlights,
                   String coverUrl,
                   List<String> gallery,
                   String videoUrl,
                   String bestSeason,
                   String transportNote,
                   List<String> tips,
                   Instant createdAt,
                   Instant updatedAt) {

    /** 三个列表归一不可变拷贝；{@code null} 归一为空数组，与 DDL 的 {@code DEFAULT ('[]')} 同语义。 */
    public City {
        highlights = highlights == null ? List.of() : List.copyOf(highlights);
        gallery = gallery == null ? List.of() : List.copyOf(gallery);
        tips = tips == null ? List.of() : List.copyOf(tips);
    }
}
