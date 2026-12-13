package com.example.app.ranking;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * add-homepage-data-aggregation：ranking 包作用域错误映射（basePackages 限定，惯例
 * 同 task 包）。422 = 契约错误码 + detail；404 = 推荐位不存在。不改全局错误形状。
 */
@RestControllerAdvice(basePackages = "com.example.app.ranking")
public class RankingApiAdvice {

    @ExceptionHandler(RankingFieldException.class)
    public ResponseEntity<Map<String, Object>> onFieldError(RankingFieldException error) {
        return ResponseEntity.unprocessableEntity()
                .body(Map.of("error", error.code(), "detail", error.getMessage()));
    }

    @ExceptionHandler(SlotNotFoundException.class)
    public ResponseEntity<Map<String, Object>> onNotFound(SlotNotFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "SLOT_NOT_FOUND", "detail", error.getMessage()));
    }
}
