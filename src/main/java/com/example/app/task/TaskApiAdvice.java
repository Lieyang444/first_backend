package com.example.app.task;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * task 包内的错误映射。用 basePackages 限定作用域，避免这个业务模块顺手改掉
 * {@code demo-api} 等其他接口的错误响应形状（design.md D-3）。
 * 400 一律是 {errors:{字段:中文文案}}；404 一律是 {error, taskId} 两个字段。
 */
@RestControllerAdvice(basePackages = "com.example.app.task")
public class TaskApiAdvice {

    /**
     * 字段级校验失败 → 400，响应体 {errors:{字段:中文文案}}。
     * 规则遇首个非法字段即抛出，所以一次请求至多报告一个字段错误。
     */
    @ExceptionHandler(TaskFieldException.class)
    public ResponseEntity<Map<String, Object>> onFieldError(TaskFieldException error) {
        return ResponseEntity.badRequest()
                .body(Map.of("errors", Map.of(error.field(), error.message())));
    }

    /** 404 回显 taskId 的码点上限：真实 id 是 36 个字符，超出者只可能是探测流量。 */
    static final int MAX_TASK_ID_ECHO_CODE_POINTS = 64;

    /**
     * 「任务不存在」→ 404，响应体恰好两个字段：error 供人读，taskId 供前端定位失败行。
     * 不用 403（等于宣布资源存在），也不用框架默认的 timestamp/status/path 错误体。
     * 回显值截断到 64 个码点，避免响应体长度随探测输入线性增长。
     */
    @ExceptionHandler(TaskNotFoundException.class)
    public ResponseEntity<Map<String, Object>> onNotFound(TaskNotFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", error.getMessage(), "taskId", truncate(error.taskId())));
    }

    private static String truncate(String taskId) {
        String value = taskId == null ? "" : taskId;
        if (value.codePointCount(0, value.length()) <= MAX_TASK_ID_ECHO_CODE_POINTS) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, MAX_TASK_ID_ECHO_CODE_POINTS));
    }

    /** 请求体连 JSON 都解析不了时，也用同一套错误形状，字段名归到 body。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> onUnreadableBody(HttpMessageNotReadableException error) {
        return ResponseEntity.badRequest()
                .body(Map.of("errors", Map.of("body", "请求体不是可解析的 JSON 对象")));
    }
}
