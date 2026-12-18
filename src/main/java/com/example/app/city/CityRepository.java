package com.example.app.city;

import java.util.List;
import java.util.Optional;

/**
 * 城市目录的<b>读侧端口</b>（change: add-city-module）。
 *
 * <p><b>这份端口只有读，没有写</b>，这是范围决定不是遗漏：本能力交付"城市列表查询 + 城市详情
 * 查看 + 分类筛选"这三件读事，写侧（管理端 CRUD）另立变更（见 {@code V6__city_module.sql} 头注）。
 * 所以测试夹具也 MUST NOT 在这里找 {@code insert}——它自己写 SQL，见 {@code CityRows} 类注。
 *
 * <p>没有 {@code existsBySlug} 之类的第三条方法：{@link CityService#detail(String)} 要把
 * "未命中"翻成 404 而<b>不</b>区分"从未存在"与"格式非法"，一次 {@link #findBySlug} 就够了，
 * 多一条存在性探针只会诱导出"先探再取"的两步写法（那既不原子，又给探测者多一个可区分的面）。
 */
public interface CityRepository {

    /**
     * 按 slug 升序取城市行。
     *
     * @param category 已校验过的分类 wire 值；<b>{@code null} 表示不按分类过滤</b>。
     *                 "空串归一为 null"是 {@link CityService} 的职责，走到这里的非 null 值
     *                 必然在 {@link CityCategory} 的合法域内，实现可以把它直接当等值条件用。
     * @param limit    已校验的行数上限，落在 {@code LIMIT_MIN..LIMIT_MAX} 内
     */
    List<City> list(String category, int limit);

    /** slug 是精确匹配、不做任何规范化；未命中返回 {@link Optional#empty()}。 */
    Optional<City> findBySlug(String slug);

    /** 清空全表，<b>仅测试使用</b>（照 {@code PostRepository#deleteAll} 的在册偏离）。 */
    void deleteAll();
}
