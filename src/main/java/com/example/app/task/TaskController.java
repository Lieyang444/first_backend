package com.example.app.task;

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
 *
 * <p>change: add-typed-controller-responses §4.2：四个出参端点的返回类型由领域 record {@code Task}
 * 改为 {@link TaskViews.TaskView}（列表由内嵌的 {@code TaskController$TaskListView} 改为
 * {@link TaskViews.TaskListView}，那个内嵌类已删除），映射只在 {@link TaskViews#from(Task)} 发生。
 * <b>线上形状逐字节不变</b>，由 {@code TaskViewKeySetTest} 的六把锁与 {@code TaskApiHttpTest} 既有断言
 * 共同担保。入参侧一件未动：{@code PATCH} 仍用 {@code JsonNode} 承载（D-6 的"字段没出现 vs 显式 null"
 * 判据依赖它），§4.4 专门复核这一行没被顺手改掉。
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
    public ResponseEntity<TaskViews.TaskView> create(@RequestBody CreateTaskRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(TaskViews.from(service.create(request)));
    }

    /** GET /api/tasks：全量列表（updatedAt 倒序），无任务时返回空 items 而非 404。 */
    @GetMapping
    public TaskViews.TaskListView list() {
        return new TaskViews.TaskListView(service.list().stream().map(TaskViews::from).toList());
    }

    /** GET /api/tasks/{taskId}：单个任务视图；读不到由 advice 转 404。 */
    @GetMapping("/{taskId}")
    public TaskViews.TaskView detail(@PathVariable String taskId) {
        return TaskViews.from(service.detail(taskId));
    }

    /** 用 JsonNode 而不是 DTO 承载请求体，才能区分"字段没出现"与"字段显式为 null"（design.md D-6）。 */
    @PatchMapping("/{taskId}")
    public TaskViews.TaskView update(@PathVariable String taskId, @RequestBody JsonNode body) {
        return TaskViews.from(service.update(taskId, body));
    }

    /** DELETE /api/tasks/{taskId}：删除成功返回 204 无响应体；不存在由 advice 转 404。 */
    @DeleteMapping("/{taskId}")
    public ResponseEntity<Void> delete(@PathVariable String taskId) {
        service.delete(taskId);
        return ResponseEntity.noContent().build();
    }
}
