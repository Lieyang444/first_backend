package com.example.app.task;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * 任务 HTTP 接口，change: add-task-management。
 * 本层只做路由与视图组装：校验、存在性判定与错误语义全部在 {@link TaskService}，
 * 异常到 HTTP 状态的映射全部在 {@link TaskApiAdvice}。
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    /** POST /api/tasks：创建成功返回 201 与完整任务视图；字段非法由 advice 转 400。 */
    @PostMapping
    public ResponseEntity<Task> create(@RequestBody CreateTaskRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    /** GET /api/tasks：全量列表（updatedAt 倒序），无任务时返回空 items 而非 404。 */
    @GetMapping
    public TaskListView list() {
        return new TaskListView(service.list());
    }

    /** GET /api/tasks/{taskId}：单个任务视图；读不到由 advice 转 404。 */
    @GetMapping("/{taskId}")
    public Task detail(@PathVariable String taskId) {
        return service.detail(taskId);
    }

    /** 用 JsonNode 而不是 DTO 承载请求体，才能区分"字段没出现"与"字段显式为 null"（design.md D-6）。 */
    @PatchMapping("/{taskId}")
    public Task update(@PathVariable String taskId, @RequestBody JsonNode body) {
        return service.update(taskId, body);
    }

    /** DELETE /api/tasks/{taskId}：删除成功返回 204 无响应体；不存在由 advice 转 404。 */
    @DeleteMapping("/{taskId}")
    public ResponseEntity<Void> delete(@PathVariable String taskId) {
        service.delete(taskId);
        return ResponseEntity.noContent().build();
    }

    /** 列表形状固定为 {items:[…]}；没有任务时是空数组而非 404。 */
    public record TaskListView(List<Task> items) {
    }
}
