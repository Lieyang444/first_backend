package com.example.app.task;

import tools.jackson.databind.JsonNode;

/**
 * 创建任务的请求体。{@code tags} 用 {@link JsonNode} 承载，
 * 以便把"tags 不是数组"这类形状错误报成字段级 400，而不是框架的反序列化错误。
 */
public record CreateTaskRequest(String title, JsonNode tags, String priority, String dueDate) {
}
