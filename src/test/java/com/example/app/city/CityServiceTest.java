package com.example.app.city;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * {@link CityService} 的口径锁（change: add-city-module，tasks 1.2）——纯单测、手写假仓储，
 * 不起 Spring 上下文：本类的全部判据都在"参数怎么解、错误怎么分诊"这一层，与库和 HTTP 无关，
 * 起上下文只会把失败原因从"校验写错了"稀释成"上下文装配错了"。
 *
 * <p><b>limit 为什么手解而不交给框架</b>：{@code @RequestParam Integer limit} 会让越界与
 * 非数字都落进 Spring 的类型转换失败，统一 400 且错误体是框架默认的
 * {@code {timestamp,status,error,path,…}} 一族——那是 {@code api-conventions} 明确排除的形状，
 * 也是 {@code contracts/city.openapi.yaml} 里 {@code limit} 声明为 {@code type: string} 的原因。
 * 因此本类断言的靶心是"<b>越界必须换成域内的 422 {@code INVALID_PAYLOAD}</b>"，
 * 而 {@code LIMIT_MIN/LIMIT_MAX/LIMIT_DEFAULT} 三个常量在这里逐字重抄一遍
 * （口径出处是 spec 的「量控」Requirement，不由被测类型的常量拼出）。
 *
 * <p><b>假仓储记录的是"传给库的那句话"</b>（{@code lastCategory}/{@code lastLimit}），
 * 不是"返回什么"。这样"空串 category 归一为不过滤"这条判据落在真正的接缝上：
 * service 若把空串原样下传，仓储会拼出 {@code WHERE category = ''} 返回空列表——
 * HTTP 层看到的仍是一个合法的 {@code {items:[]}}，只有这里能看出差别。
 */
class CityServiceTest {

    /** spec「量控」Requirement 的三个值，逐字重抄。 */
    private static final int LIMIT_MIN = 1;
    private static final int LIMIT_MAX = 50;
    private static final int LIMIT_DEFAULT = 20;

    private static final Instant MOMENT = Instant.parse("2026-01-02T03:04:05.000Z");

    private final FakeRepository repository = new FakeRepository();
    private final CityService service = new CityService(repository);

    // --------------------------------------------------------------- limit 手解

    @Test
    void omittedLimitAsksTheRepositoryForTheDefault() {
        service.list(null, null);

        assertThat(repository.lastLimit).as("缺省 limit").isEqualTo(LIMIT_DEFAULT);
        assertThat(repository.listCallCount).isEqualTo(1);
    }

    @Test
    void blankLimitIsTheDefaultToo_richerThanAbsent() {
        // ?limit=（带了键但值为空）与不带键是同一个意思：都是"调用方没表态"，不是"调用方要 0 条"。
        service.list(null, "");
        assertThat(repository.lastLimit).isEqualTo(LIMIT_DEFAULT);

        service.list(null, "   ");
        assertThat(repository.lastLimit).isEqualTo(LIMIT_DEFAULT);
    }

    @Test
    void bothBoundsAreAcceptableAndSurroundingsAreNot() {
        service.list(null, String.valueOf(LIMIT_MIN));
        assertThat(repository.lastLimit).isEqualTo(LIMIT_MIN);

        service.list(null, String.valueOf(LIMIT_MAX));
        assertThat(repository.lastLimit).isEqualTo(LIMIT_MAX);

        // 越界的两条必须判红而不是"悄悄夹到边界"：静默截断会让调用方以为自己拿到了 51 条。
        assertThat(rejectFor(() -> service.list(null, "0"))).isSameAs(CityIssue.INVALID_PAYLOAD);
        assertThat(rejectFor(() -> service.list(null, String.valueOf(LIMIT_MAX + 1))))
                .isSameAs(CityIssue.INVALID_PAYLOAD);
        assertThat(rejectFor(() -> service.list(null, "-1"))).isSameAs(CityIssue.INVALID_PAYLOAD);
    }

    @Test
    void nonNumericLimitIsInvalidPayloadWithTheReceivedValueInDetail() {
        CityRejectException rejection =
                catchThrowableOfType(() -> service.list(null, "abc"), CityRejectException.class);

        assertThat(rejection.issue()).isSameAs(CityIssue.INVALID_PAYLOAD);
        assertThat(rejection.detail()).as("detail 要带收到的原文，否则调用方无从知道是哪个值惹的").contains("abc");
    }

    @Test
    void outOfRangeDetailCarriesTheReceivedNumberToo() {
        assertThat(rejectDetailFor("0")).contains("0");
        assertThat(rejectDetailFor("51")).contains("51");
    }

    @Test
    void surroundedByWhitespaceNumberIsAcceptedAfterTrim() {
        // 与 ranking 域 parseLimit 同一口径（Integer.parseInt(raw.trim())）：
        // 前后空白是浏览器/脚本常见噪声，不构成"格式非法"。
        service.list(null, " 21 ");

        assertThat(repository.lastLimit).isEqualTo(21);
    }

    // --------------------------------------------------------------- category 校验

    @Test
    void absentOrBlankCategoryMeansNoFilter() {
        service.list(null, null);
        assertThat(repository.lastCategory).as("缺省分类必须是「不过滤」而不是空串条件").isNull();

        service.list("", null);
        assertThat(repository.lastCategory).isNull();

        service.list("   ", null);
        assertThat(repository.lastCategory).isNull();
    }

    @Test
    void allSixClosedValuesPassThroughVerbatim() {
        for (CityCategory category : CityCategory.values()) {
            service.list(category.wire(), null);

            assertThat(repository.lastCategory)
                    .as("分类 %s 应原样下传", category.wire())
                    .isEqualTo(category.wire());
        }
        assertThat(CityCategory.values()).as("封闭枚举恰六值（spec 分类 Requirement）").hasSize(6);
    }

    @Test
    void unknownCategoryIsRejectedWithTheReceivedValueInDetail() {
        CityRejectException rejection =
                catchThrowableOfType(() -> service.list("bogus", null), CityRejectException.class);

        assertThat(rejection.issue()).isSameAs(CityIssue.UNKNOWN_CATEGORY);
        assertThat(rejection.detail()).contains("bogus");
    }

    @Test
    void categoryCaseIsNotForgiven() {
        // 封闭枚举的合法域是六个<b>小写</b>拼写。把 Historic 读成 historic 是"宽容解析"，
        // 而宽容解析会让同一个分类有两个对外标识，日后统计与筛选各认一半。
        assertThat(rejectFor(() -> service.list("Historic", null)))
                .isSameAs(CityIssue.UNKNOWN_CATEGORY);
    }

    @Test
    void whenBothParametersAreBadCategoryIsTheOneReported() {
        // 一次只报一个错是契约里的错误体形状（恰两键、单条 detail）决定的；
        // 固定「先分类后量控」，否则同一请求在不同实现下可能吐不同错误码，消费侧没法稳定分支。
        assertThat(rejectFor(() -> service.list("bogus", "0"))).isSameAs(CityIssue.UNKNOWN_CATEGORY);
    }

    // --------------------------------------------------------------- 详情合流 404

    @Test
    void detailReturnsTheRowFoundBySlug() {
        City hangzhou = city("hangzhou", CityCategory.HISTORIC);
        repository.rows.add(hangzhou);

        assertThat(service.detail("hangzhou")).isEqualTo(hangzhou);
        assertThat(repository.lastLookupSlug).isEqualTo("hangzhou");
    }

    @Test
    void missingSlugIsCityNotFound() {
        assertThat(rejectFor(() -> service.detail("nowhere-at-all")))
                .isSameAs(CityIssue.CITY_NOT_FOUND);
    }

    @Test
    void notFoundDetailIsFixedTextCarryingNoSlug() {
        // 404 防探测判据（spec「不泄露存在性差异」+ 本变更 HTTP 测的逐字节同形断言）要求
        // 不同 slug 的 404 体完全一致。若这里把收到的 slug 拼进 detail，两条 404 就会
        // 在字节上分叉——「这个 slug 长得像有戏但没查到」的信息量就泄露出去了。
        CityRejectException first =
                catchThrowableOfType(() -> service.detail("hangzhou "), CityRejectException.class);
        CityRejectException second =
                catchThrowableOfType(() -> service.detail("totally-different"), CityRejectException.class);

        assertThat(first.detail()).isEqualTo(CityIssue.CITY_NOT_FOUND.detail());
        assertThat(first.detail()).isEqualTo(second.detail());
    }

    @Test
    void slugIsPassedToTheRepositoryUnNormalized() {
        // 库里放一行 slug = "hang zhou"，然后用大小写不同的原文去查：如果服务层偷偷做了
        // 小写化或 trim，这一枪就会命中它。断言 404 + 下传原文，两件事一起锁。
        // 规范化会让两个不同的库里行在应用侧合成同一个资源，那种"看起来能用"比一致的 404 难查。
        repository.rows.add(city("hang zhou", CityCategory.HISTORIC));

        assertThat(rejectFor(() -> service.detail("Hang Zhou"))).isSameAs(CityIssue.CITY_NOT_FOUND);
        assertThat(repository.lastLookupSlug).isEqualTo("Hang Zhou");
    }

    // --------------------------------------------------------------- 夹具

    private CityIssue rejectFor(Runnable call) {
        return catchThrowableOfType(call::run, CityRejectException.class).issue();
    }

    private String rejectDetailFor(String rawLimit) {
        return catchThrowableOfType(() -> service.list(null, rawLimit),
                CityRejectException.class).detail();
    }

    private static City city(String slug, CityCategory category) {
        return new City(0L, slug, "城市·" + slug, slug.toUpperCase(), category, "一句话摘要",
                "测试省", 30.123456, 120.123456, "Asia/Shanghai", "长文文化描述",
                List.of("亮点一", "亮点二"), "https://cdn.example.com/cover.png",
                List.of("https://cdn.example.com/g1.png"), "https://cdn.example.com/v.mp4",
                "春季", "高铁直达", List.of("旺季需提前预约"), MOMENT, MOMENT);
    }

    /** 记录"下传给库的那句话"的假仓储；返回集按 slug 升序，与真 SQL 的 {@code ORDER BY slug} 同形。 */
    private static final class FakeRepository implements CityRepository {

        final List<City> rows = new ArrayList<>();

        String lastCategory;
        int lastLimit;
        String lastLookupSlug;
        int listCallCount;

        @Override
        public List<City> list(String category, int limit) {
            listCallCount++;
            lastCategory = category;
            lastLimit = limit;
            return rows.stream()
                    .filter(row -> category == null || category.equals(row.category().wire()))
                    .sorted(Comparator.comparing(City::slug))
                    .limit(limit)
                    .toList();
        }

        @Override
        public Optional<City> findBySlug(String slug) {
            lastLookupSlug = slug;
            return rows.stream().filter(row -> row.slug().equals(slug)).findFirst();
        }

        @Override
        public void deleteAll() {
            rows.clear();
        }
    }
}
