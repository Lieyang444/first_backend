package com.example.app.ranking;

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
 */
@RestController
@RequestMapping("/api/admin/recommend-slots")
class RecommendAdminController {

    private final RecommendAdminService service;

    RecommendAdminController(RecommendAdminService service) {
        this.service = service;
    }

    @PostMapping
    ResponseEntity<String> create(@RequestBody JsonNode body) {
        return json(service.create(body), 201);
    }

    @GetMapping
    ResponseEntity<String> list(@RequestParam(name = "page", defaultValue = "home") String page) {
        return json(service.list(page), 200);
    }

    @PutMapping("/{id}")
    ResponseEntity<String> replace(@PathVariable long id, @RequestBody JsonNode body) {
        return json(service.replace(id, body), 200);
    }

    @PatchMapping("/{id}")
    ResponseEntity<String> patch(@PathVariable long id, @RequestBody JsonNode body) {
        return json(service.patch(id, body), 200);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<String> json(String body, int status) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
