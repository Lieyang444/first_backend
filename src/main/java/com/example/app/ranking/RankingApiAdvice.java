package com.example.app.ranking;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * add-homepage-data-aggregation：ranking 包作用域错误映射（basePackages 限定，惯例
 * 同 task 包）。422 = 契约错误码 + detail；404 = 推荐位不存在。不改全局错误形状。
 *
 * <p>add-typed-controller-responses §7.2 把两个 handler 的载荷从 {@code Map<String, Object>}
 * 换成 {@link RankingError}。状态码、错误码、detail 文案一概未动；改的是"形状由谁说出口"，
 * 顺带让键序第一次确定（{@code Map.of} 的迭代序带随机盐，见 {@link RankingError} 类注）。
 */
@RestControllerAdvice(basePackages = "com.example.app.ranking")
public class RankingApiAdvice {

    @ExceptionHandler(RankingFieldException.class)
    public ResponseEntity<RankingError> onFieldError(RankingFieldException error) {
        return ResponseEntity.unprocessableEntity()
                .body(new RankingError(error.code(), error.getMessage()));
    }

    @ExceptionHandler(SlotNotFoundException.class)
    public ResponseEntity<RankingError> onNotFound(SlotNotFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new RankingError("SLOT_NOT_FOUND", error.getMessage()));
    }
}
