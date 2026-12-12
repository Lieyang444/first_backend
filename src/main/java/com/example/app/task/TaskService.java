package com.example.app.task;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * 任务用例编排：change: add-task-management。
 * 所有字段校验都发生在写仓储之前，因此非法请求不会留下部分写入；
 * "读不到这个 id"的结论集中在 {@link #requireFound(String)} 一个出口（design.md D-3）。
 */
@Service
public class TaskService {

    private final TaskRepository repository;

    public TaskService(TaskRepository repository) {
        this.repository = repository;
    }

    /** 创建任务：可选字段缺省为 tags=[]、priority=MEDIUM、dueDate=null。 */
    public Task create(CreateTaskRequest request) {
        String title = TaskRules.title(request.title());
        List<String> tags = tags(request.tags());
        TaskPriority priority = request.priority() == null
                ? TaskPriority.MEDIUM
                : TaskRules.priority(request.priority());
        LocalDate dueDate = request.dueDate() == null ? null : TaskRules.dueDate(request.dueDate());
        Instant now = clockNow();
        return repository.save(Task.newOf(UUID.randomUUID().toString(), title, tags, priority, dueDate, now));
    }

    /** 全部任务，按 updatedAt 倒序；同一时刻以 taskId 保证稳定次序。 */
    public List<Task> list() {
        return repository.findAll().stream()
                .sorted(java.util.Comparator.comparing(Task::updatedAt).thenComparing(Task::taskId).reversed())
                .toList();
    }

    /** 详情：读不到就是「任务不存在」，与更新、删除共用同一个出口。 */
    public Task detail(String taskId) {
        return requireFound(taskId);
    }

    /**
     * 局部更新：请求体里没出现的字段保持原值；显式为 null 的可选字段被清空或回落缺省
     * （dueDate 到 null、tags 到空数组、priority 到 MEDIUM），title 不可置 null；tags 整体替换。
     * 存在性判定排在字段校验之前：不存在的 id 无论配多离谱的请求体都得到 404 而不是 400。
     * 全部校验先于写仓储，因此非法请求不会留下部分写入。
     */
    public Task update(String taskId, JsonNode body) {
        Task task = requireFound(taskId);
        if (body == null || !body.isObject()) {
            throw new TaskFieldException("body", "请求体必须是 JSON 对象");
        }
        if (!body.has("title") && !body.has("tags") && !body.has("priority") && !body.has("dueDate")) {
            throw new TaskFieldException("body", "至少需要提供一个待更新的字段：title、tags、priority、dueDate");
        }
        String title = body.has("title") ? TaskRules.title(text(body.get("title"))) : task.title();
        List<String> tags = body.has("tags") ? tags(body.get("tags")) : task.tags();
        TaskPriority priority = body.has("priority")
                ? (body.get("priority").isNull() ? TaskPriority.MEDIUM : TaskRules.priority(text(body.get("priority"))))
                : task.priority();
        LocalDate dueDate = body.has("dueDate")
                ? (body.get("dueDate").isNull() ? null : TaskRules.dueDate(text(body.get("dueDate"))))
                : task.dueDate();
        return repository.save(task.withUpdatedFields(title, tags, priority, dueDate, clockNow()));
    }

    /** 物理删除：先确认存在，不存在与已删除走同一个 404 出口，不承诺幂等成功。 */
    public void delete(String taskId) {
        requireFound(taskId);
        repository.delete(taskId);
    }

    /**
     * 「任务不存在」的唯一出口（design.md D-3）：id 格式非法、任务从未存在、任务已被删除
     * 三种成因在这里合流成同一个异常，所以它们的响应逐项不可区分。
     * 刻意不做 id 格式预校验——一旦为格式非法返回 400，一致性就出现了可被探测的裂缝。
     */
    private Task requireFound(String taskId) {
        return repository.findById(taskId).orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    /**
     * 标签形状校验 + 归一化。JSON 层的"是不是数组、每项是不是字符串"在这里落地，
     * 使形状错误也走统一的 {@code {errors:{tags:…}}} 而不是框架默认错误体。
     */
    private static List<String> tags(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new TaskFieldException("tags", "标签必须是字符串数组");
        }
        List<String> raw = new ArrayList<>();
        for (JsonNode element : node) {
            if (!element.isTextual()) {
                throw new TaskFieldException("tags", "标签必须是字符串数组，每项都应为字符串");
            }
            raw.add(element.asText());
        }
        return TaskRules.tags(raw);
    }

    /**
     * 写入时间戳：截断到微秒，使序列化结果的小数秒固定为 0、3 或 6 位
     * （spec「错误响应与通用约定」的时间戳格式），前端与测试都能稳定断言。
     */
    private static Instant clockNow() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** JSON 值的文本形态：缺失或显式 null 都归一为 null，交给各字段规则去表达语义。 */
    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asText();
    }
}
