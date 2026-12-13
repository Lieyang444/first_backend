package com.example.app.ranking;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * add-homepage-data-aggregation：公开读接口（契约 contracts/home-ranking.openapi.yaml）。
 * limit 以原始字符串接收再手解——非数字/越界统一 INVALID_LIMIT 422，不走 Spring 的
 * 类型转换 400；榜单体是 RankingService 产出的缓存体，这里只加 X-Cache 与 Content-Type。
 */
@RestController
@RequestMapping("/api/home")
class HomeController {

    static final int LIMIT_MIN = 1;
    static final int LIMIT_MAX = 20;
    static final int LIMIT_DEFAULT = 10;

    private final RankingService rankings;

    HomeController(RankingService rankings) {
        this.rankings = rankings;
    }

    @GetMapping("/top-spots")
    ResponseEntity<String> topSpots(@RequestParam(name = "limit", required = false) String limit) {
        return respond(rankings.topSpots(parseLimit(limit)));
    }

    @GetMapping("/hot-posts")
    ResponseEntity<String> hotPosts(@RequestParam(name = "limit", required = false) String limit) {
        return respond(rankings.hotPosts(parseLimit(limit)));
    }

    private static ResponseEntity<String> respond(RankingService.RankedBody body) {
        return ResponseEntity.ok()
                .header("X-Cache", body.cacheHit() ? "HIT" : "MISS")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body.json());
    }

    private static int parseLimit(String raw) {
        if (raw == null || raw.isBlank()) {
            return LIMIT_DEFAULT;
        }
        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new RankingFieldException("INVALID_LIMIT", "limit 必须是 1..20 的整数，收到：" + raw);
        }
        if (value < LIMIT_MIN || value > LIMIT_MAX) {
            throw new RankingFieldException("INVALID_LIMIT", "limit 必须在 1..20 之间，收到：" + value);
        }
        return value;
    }
}
