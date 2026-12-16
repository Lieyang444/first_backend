package com.example.app.task;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 任务<b>领域对象</b>，对外视图见 {@link TaskViews}（change: add-typed-controller-responses §4.2）。
 *
 * <p>本类型的组件清单由领域需要决定，不再与线上契约同体。历史上它"同时是对外视图"（原类注就这么写），
 * 于是给它加 {@code ownerId}／{@code status}／{@code version} 这类纯领域字段会<b>静默扩契约</b>——
 * {@code TECH_SELECTION.md} B5 要拆的正是这个。今天七个组件恰好等于线上七键，那是历史巧合而非约束：
 * 领域加字段不必改 {@code TaskViews}，要对外说才改，且必须同时过 {@code TaskViewKeySetTest} 与守卫白名单。
 *
 * <p>字段命名一律 camelCase；不含 ownerId/userId 等归属字段，也不含 status/version。
 * 字段可空性与取值域的权威出处是 spec「任务数据模型」属性总表，不在本类复述。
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
