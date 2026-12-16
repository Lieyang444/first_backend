package com.example.app.ranking;

import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * add-homepage-data-aggregation：公开读接口（契约 contracts/home-ranking.openapi.yaml）。
 * limit 以原始字符串接收再手解——非数字/越界统一 INVALID_LIMIT 422，不走 Spring 的
 * 类型转换 400；榜单载荷是 {@link RankingService} 产出的 {@link RankingViews} 视图列表（缓存里装的
 * 也是它，见 {@link RankingCache} 类注），本类只加 X-Cache 与显式 Content-Type，序列化交给 MVC 的
 * 消息转换器。改造前这里返回 {@code ResponseEntity<String>}、序列化在服务层手工完成，
 * add-typed-controller-responses design D-2 把两者换了位置。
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
    ResponseEntity<List<RankingViews.TopSpotItem>> topSpots(
            @RequestParam(name = "limit", required = false) String limit) {
        return respond(rankings.topSpots(parseLimit(limit)));
    }

    @GetMapping("/hot-posts")
    ResponseEntity<List<RankingViews.HotPostItem>> hotPosts(
            @RequestParam(name = "limit", required = false) String limit) {
        return respond(rankings.hotPosts(parseLimit(limit)));
    }

    private static <T> ResponseEntity<List<T>> respond(RankingService.RankedBody<T> body) {
        return ResponseEntity.ok()
                .header("X-Cache", body.cacheHit() ? "HIT" : "MISS")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body.items());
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
