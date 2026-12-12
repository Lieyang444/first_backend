package com.example.app;

/** GET /api/hello 的响应体（demo-api spec：包含非空 message 字段）。 */
public record HelloResponse(String message) {
}
