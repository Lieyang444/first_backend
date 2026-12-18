package com.example.app.city;

import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * city 的两条公开读端点（契约 {@code contracts/city.openapi.yaml}）。
 *
 * <p>本类刻意薄到只干三件事：把查询参数<b>以原始字符串</b>交给 {@link CityService}、
 * 把领域列表映射成视图、给响应显式写上 {@code Content-Type}。序列化交给 MVC 的消息转换器，
 * 参数校验一个都不写在这里——理由见 {@link CityService} 类注。
 *
 * <p>{@code limit} 与 {@code category} 都声明为 {@code String} 且 {@code required = false}：
 * 换成 {@code Integer}/{@code @RequestParam(defaultValue)} 会让越界与非数字落进 Spring 的
 * 类型转换失败，统一 400 并吐框架默认错误体，那既不是契约声明的 422 两键体，
 * 也让 {@link CityIssue} 这个单一出处形同虚设。
 *
 * <p>类是包级私有（与 {@code HomeController}、{@code AuthController} 同一形态）：
 * 它不需要被包外引用，而 {@code @RestController} 的探测不看可见性。
 */
@RestController
@RequestMapping("/api/cities")
class CityController {

    private final CityService cities;

    CityController(CityService cities) {
        this.cities = cities;
    }

    /** 城市列表：slug 升序，可按分类筛选，可限量。空目录是 200 加空数组。 */
    @GetMapping
    ResponseEntity<CityViews.CityListView> list(
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "limit", required = false) String limit) {
        List<CityViews.CitySummaryView> items = cities.list(category, limit).stream()
                .map(CityViews::summaryFrom)
                .toList();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CityViews.CityListView(items));
    }

    /** 城市详情：十九键全量。未命中由 advice 翻成 404 两键体，本类不管错误。 */
    @GetMapping("/{slug}")
    ResponseEntity<CityViews.CityDetailView> detail(@PathVariable("slug") String slug) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(CityViews.detailFrom(cities.detail(slug)));
    }
}
