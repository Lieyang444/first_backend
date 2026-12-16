package com.example.app.task;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * add-typed-controller-responses §4.2：task 域<b>全部</b>对外形状。
 *
 * <p>此前 {@code Task} 一个 record 同时充当领域对象与对外视图（它自己的类注就写着"同时是对外视图"），
 * 违反 {@code TECH_SELECTION.md} B5「DTO 与 Entity 分离」。病灶不是不好看，而是这两件事的变更原因
 * 根本不同：领域加一个 {@code ownerId} 或 {@code version} 是业务演进，可它一旦落在同一个类型上就
 * <b>自动变成线上字段</b>——今天给 {@code Task} 加 {@code ownerId} 全仓没有一处会红。分开之后，领域字段
 * 要出去必须在 {@link TaskView} 显式加组件并改守卫白名单，"顺手带一个字段"这条路被机器堵住。
 *
 * <p>{@link #from(Task)} 是<b>唯一</b>映射点。刻意不提供 {@code TaskView} 到 {@code Task} 的反向映射，
 * 也不提供批量方法的隐式循环：视图只出不进，反向映射迟早被人拿来绕过 service 直接落库。列表映射
 * 写在调用点（{@code TaskController.list()}）而不是这里加个 {@code fromList}，是为了让"这里只有
 * 一对一映射"这条性质一眼可见、无需搜索调用点确认。
 */
public final class TaskViews {

    private TaskViews() {
    }

    /**
     * 任务对外视图，七组件、顺序与 {@code openspec/specs/task/spec.md} 「任务数据模型」属性总表一致。
     *
     * <p>{@code priority} 是 {@link String} 而不是 {@link TaskPriority}：领域枚举出现在载荷里就是
     * B5 的违例本身（§4.3 的突变靶正是把它改回枚举，届时 {@code ResponseSurfaceArchitectureTest} 的
     * {@code FORBIDDEN_TYPE} 必须判红）。序列化结果与今天逐字节相同——{@code TaskPriority} 今天就是按
     * 枚举名（{@code LOW}/{@code MEDIUM}/{@code HIGH}）上线的，映射点必须继续吐大写名，
     * {@code TaskViewKeySetTest} 的取值域断言守这一条。
     *
     * <p>刻意不加 {@code @JsonInclude(NON_NULL)}：规格里 {@code dueDate} 是"可为 null"而非"可省略"，
     * 客户端有权无条件读七键。该决定由 {@code TaskViewKeySetTest.omittedDueDateStaysPresentAsJsonNull}
     * 锁住，改这一行会当场红两把锁。
     */
    public record TaskView(String taskId,
                           String title,
                           List<String> tags,
                           String priority,
                           LocalDate dueDate,
                           Instant createdAt,
                           Instant updatedAt) {
    }

    /** 列表形状固定为 {@code {items:[…]}}；没有任务时是空数组而非 404（语义与原 {@code TaskController.TaskListView} 一致）。 */
    public record TaskListView(List<TaskView> items) {
    }

    /**
     * 领域对象 → 对外视图的唯一映射点。
     *
     * <p>{@code tags} 不再复制：{@code Task} 的紧凑构造器已保证它是不可变拷贝，视图再 {@code copyOf}
     * 一次只是把一个不变量伪装成两处在维护。{@code priority} 用 {@code name()} 而非 {@code toString()}
     * 或 {@code ordinal()}：前两者里只有 {@code name()} 与今天的 wire 等价且不受枚举内方法改写影响。
     */
    public static TaskView from(Task task) {
        return new TaskView(task.taskId(), task.title(), task.tags(), task.priority().name(),
                task.dueDate(), task.createdAt(), task.updatedAt());
    }
}
