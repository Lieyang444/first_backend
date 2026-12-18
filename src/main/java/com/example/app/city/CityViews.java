package com.example.app.city;

import java.time.Instant;
import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/**
 * city 域<b>全部</b>对外形状（change: add-city-module）：列表外壳、六键摘要、十九键详情。
 * 出参一律是具名 record 且落在本类内，领域对象直接当出参是违例
 * （{@code ResponseSurfaceArchitectureTest} 会红，{@link City} 也已进 {@code FORBIDDEN}）。
 *
 * <p><b>键名走 snake_case</b>，与本仓另外两条并存路径不同（{@code task}/{@code post} 域用
 * camelCase 不挂注解，{@code auth} 域用逐字段 {@code @JsonProperty}）。选 {@code @JsonNaming}
 * 的理由是这份契约的读者是景点指南口径的复用者：{@code cover_url}、{@code best_season} 这些
 * 键名在 {@code contracts/home-ranking.openapi.yaml} 与 attraction 指南里已经是 snake_case，
 * 同一份数据模型跨接口换拼写规则会让人怀疑它们是不是两套东西。
 *
 * <p><b>注解必须逐类挂，且必须从 {@code tools.jackson} 半包导入。</b>两件事都是实测坑，
 * 记在 {@code AuthDtos} 类注：① {@code @JsonNaming} 逐序列化类生效，挂在 {@code CityViews}
 * 这个外壳类上对它内部的三个 record <b>一个都不管</b>；② 本仓跑 Jackson 3
 * （{@code tools.jackson.*}），从 {@code com.fasterxml.jackson.databind.annotation.JsonNaming}
 * 导入<b>编译通过、运行期一声不响地不生效</b>，症状就是键名静默回到 camelCase。
 * 反射读 record 组件序读不到这件事，所以 {@code CityViewKeySetTest} 是线上级判据、不是形式判据。
 *
 * <p>三个 record 都<b>不</b>挂 {@code @JsonInclude(NON_NULL)}：spec 写明可为 null 的键
 * MUST NOT 省略——"可为 null"与"可省略"对客户端是两个契约，前者才允许无条件读十九个键。
 */
public final class CityViews {

    private CityViews() {
    }

    /**
     * 列表外壳，恰一键 {@code items}。
     *
     * <p>不提供 {@code offset}/{@code total}/{@code nextCursor}：本能力没有翻页契约，
     * 只有一个 {@code limit} 上限。空目录出空数组而不是 404，也在这份形状的语义里。
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CityListView(List<CitySummaryView> items) {
    }

    /**
     * 列表元素，恰六键。
     *
     * <p>{@code category} 是 {@link String} 而不是 {@link CityCategory}：领域枚举出现在载荷里
     * 就是 {@code TECH_SELECTION.md} B5 的违例本身，映射点必须吐 {@link CityCategory#wire()}。
     *
     * <p>{@code description} 与三个数组<b>不在</b>这里：卡片不需要长文本，把它放进列表会让
     * 一次目录请求的体积随行数线性放大在长文上。要长文请走详情端点。
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CitySummaryView(String slug,
                                 String name,
                                 String nameEn,
                                 String category,
                                 String summary,
                                 String coverUrl) {
    }

    /**
     * 详情视图，恰十九键，顺序为基础 → 地理 → 文化 → 媒体 → 实用 → 两个时刻。
     *
     * <p>{@code id} 不在其中：对外标识是 {@code slug}，自增主键不出门（spec 把 {@code id}
     * 的定位写成"未来景点域的内部引用目标"，那是跨域值域，不是公开句柄）。
     *
     * <p>三个数组键（{@code highlights}/{@code gallery}/{@code tips}）恒为数组：库里的
     * {@code DEFAULT ('[]')} 与 {@link JdbcCityRepository} 的解码共同保证，
     * 消费侧可以无条件遍历而不必先判 null。
     */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CityDetailView(String slug,
                                String name,
                                String nameEn,
                                String category,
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
    }

    /**
     * 领域对象 → 摘要视图。三个数组字段刻意不读：它们在摘要里没有对应键，
     * 这行"少抄三个字段"就是摘要与详情的契约差别本身。
     */
    public static CitySummaryView summaryFrom(City city) {
        return new CitySummaryView(city.slug(), city.name(), city.nameEn(), city.category().wire(),
                city.summary(), city.coverUrl());
    }

    /** 领域对象 → 详情视图；{@code id} 是唯一被丢掉的领域字段。 */
    public static CityDetailView detailFrom(City city) {
        return new CityDetailView(city.slug(), city.name(), city.nameEn(), city.category().wire(),
                city.summary(), city.province(), city.latitude(), city.longitude(), city.timezone(),
                city.description(), city.highlights(), city.coverUrl(), city.gallery(),
                city.videoUrl(), city.bestSeason(), city.transportNote(), city.tips(),
                city.createdAt(), city.updatedAt());
    }
}
