package com.example.app.ranking;

import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * add-homepage-data-aggregation：推荐位管理 CRUD（契约 D-3）。鉴权不在本层——
 * {@link AdminAuthFilter} 在 servlet 层 fail-closed（spec「未配置 token 一律 401」），
 * 到这里必是已鉴权请求。请求体用 JsonNode 承载以区分「字段缺席」与「显式 null」（PATCH 语义）。
 *
 * <p>四条有体的出参在 add-typed-controller-responses §6.2 之后是
 * {@link RankingViews.RecommendSlotView}（集合端点是它的 {@code List}），不再是服务层拼好的
 * {@code String}；{@code DELETE} 的 204 无体不变。<b>入参侧的三个 {@code @RequestBody JsonNode}
 * 一行未改</b>——请求体的类型化在 proposal 里被明确划为 Out of Scope，本类因此是"出参强类型、
 * 入参按原样接收"的形状，这个不对称是有意的边界而不是半成品。
 */
@RestController
@RequestMapping("/api/admin/recommend-slots")
class RecommendAdminController {

    private final RecommendAdminService service;

    RecommendAdminController(RecommendAdminService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<RankingViews.RecommendSlotView> create(@RequestBody JsonNode body) {
        return json(service.create(body), 201);
    }

    @GetMapping
    ResponseEntity<List<RankingViews.RecommendSlotView>> list(
            @RequestParam(name = "page", defaultValue = "home") String page) {
        return json(service.list(page), 200);
    }

    @PutMapping("/{id}")
    ResponseEntity<RankingViews.RecommendSlotView> replace(@PathVariable long id, @RequestBody JsonNode body) {
        return json(service.replace(id, body), 200);
    }

    @PatchMapping("/{id}")
    ResponseEntity<RankingViews.RecommendSlotView> patch(@PathVariable long id, @RequestBody JsonNode body) {
        return json(service.patch(id, body), 200);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** 泛型化是为了四条出参换类型时不动这里：状态码与显式 {@code Content-Type} 的挂法原样保留。 */
    private static <T> ResponseEntity<T> json(T body, int status) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
