package com.example.app.task;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 任务领域对象，同时是对外视图：字段命名一律 camelCase，恰好七个字段
 * （不含 ownerId/userId 等归属字段，也不含 status/version）。见 spec「任务数据模型」。
 */
public record Task(String taskId,
                   String title,
                   List<String> tags,
                   TaskPriority priority,
                   LocalDate dueDate,
                   Instant createdAt,
                   Instant updatedAt) {

    /** 规范化构造：null 标签归一为空数组，且一律持不可变拷贝，构造完成后不受外部列表变动影响。 */
    public Task {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    /** 新建任务：createdAt 与 updatedAt 取同一时刻 now。 */
    static Task newOf(String taskId, String title, List<String> tags, TaskPriority priority,
                      LocalDate dueDate, Instant now) {
        return new Task(taskId, title, tags, priority, dueDate, now, now);
    }

    /** 派生一个字段已更新、updatedAt 刷新、createdAt 保持不变的副本。 */
    Task withUpdatedFields(String newTitle, List<String> newTags, TaskPriority newPriority,
                           LocalDate newDueDate, Instant now) {
        return new Task(taskId, newTitle, newTags, newPriority, newDueDate, createdAt, now);
    }
}
