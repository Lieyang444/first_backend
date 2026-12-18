package com.example.app.city;

import java.util.List;

/**
 * 城市目录的用例层（change: add-city-module）：两个读用例的参数口径 + 404 合流。
 *
 * <p><b>校验为什么住在这里而不是 controller</b>：{@code ranking} 域把 {@code parseLimit} 放在
 * {@code HomeController} 里，本域放在 service 里，差别是 city 的两个校验都需要在
 * <b>两个</b>地方保持同一口径——HTTP 端点与未来的内部调用（景点域按城市筛选时也会走
 * {@link #list}）。放在 controller 就等于给每个新调用方重新发明一次校验的机会。
 *
 * <p>代价也要记在这里：service 的入参因此是<b>原始字符串</b>而不是 {@code int}，
 * {@code LIMIT_*} 三个常量也归本类持有。这是"越界不走框架 400"这条契约决定的直接后果
 * ——{@code @RequestParam Integer limit} 会让 controller 拿到一个已经替调用方兜好底的值。
 */
public class CityService {

    /** spec「量控」Requirement：闭区间 {@code 1..50}，缺省 20。 */
    static final int LIMIT_MIN = 1;
    static final int LIMIT_MAX = 50;
    static final int LIMIT_DEFAULT = 20;

    private final CityRepository cities;

    public CityService(CityRepository cities) {
        this.cities = cities;
    }

    /**
     * 城市列表，slug 升序。
     *
     * @param rawCategory 查询参数原文；{@code null}/空白 = 不过滤；非空且不在合法域内判
     *                    {@link CityIssue#UNKNOWN_CATEGORY}
     * @param rawLimit    查询参数原文；{@code null}/空白 = {@value #LIMIT_DEFAULT}；
     *                    非数字或越界判 {@link CityIssue#INVALID_PAYLOAD}
     */
    public List<City> list(String rawCategory, String rawLimit) {
        // 顺序固定：一次只报一个错是"错误体恰一条 detail"这个形状决定的，
        // 不固定顺序的话同一请求可能在不同实现下吐不同错误码，消费侧无法稳定分支。
        String category = parseCategory(rawCategory);
        int limit = parseLimit(rawLimit);
        return cities.list(category, limit);
    }

    /**
     * 城市详情。未命中一律 {@link CityIssue#CITY_NOT_FOUND}，<b>不</b>区分
     * "从未存在"与"格式非法"（后者在本域根本不是一个独立判据：slug 没有格式规则，
     * 只有"库里有没有这一行"）。
     *
     * <p>不做任何规范化（不 trim、不小写化、不解百分号）：规范化会把两个不同的库里行
     * 在应用侧合成同一个资源，那种"看起来能用"的行为比一致的 404 更难排查，
     * 也会让 404 的同形判据失去落点。
     */
    public City detail(String slug) {
        return cities.findBySlug(slug).orElseThrow(CityIssue.CITY_NOT_FOUND::reject);
    }

    /** 空与空白都是"调用方没表态"，归一为 {@code null}（不过滤）而不是空串等值条件。 */
    private static String parseCategory(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if (!CityCategory.known(raw)) {
            throw CityIssue.UNKNOWN_CATEGORY.reject("未知的城市分类：" + raw
                    + "，合法值为 historic、modern、nature、coastal、food、frontier");
        }
        return raw;
    }

    /** 原始字符串手解；前后空白按 {@link Integer#parseInt(String)} 前 trim，越界不夹取、直接判红。 */
    private static int parseLimit(String raw) {
        if (raw == null || raw.isBlank()) {
            return LIMIT_DEFAULT;
        }
        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (NumberFormatException notNumeric) {
            throw CityIssue.INVALID_PAYLOAD.reject("limit 必须是 " + LIMIT_MIN + ".." + LIMIT_MAX
                    + " 的整数，收到：" + raw);
        }
        if (value < LIMIT_MIN || value > LIMIT_MAX) {
            // 不夹到边界：静默截断会让调用方以为自己拿到了 51 条，而它只拿到 50 条。
            throw CityIssue.INVALID_PAYLOAD.reject("limit 必须在 " + LIMIT_MIN + ".." + LIMIT_MAX
                    + " 之间，收到：" + value);
        }
        return value;
    }
}
