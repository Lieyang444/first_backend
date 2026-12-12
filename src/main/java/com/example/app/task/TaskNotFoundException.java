package com.example.app.task;

/**
 * 「任务不存在」。只由 {@link TaskService#requireFound} 抛出，
 * 由 {@link TaskApiAdvice} 映射为 404 的 {error, taskId}；
 * id 格式非法、任务从未存在、任务已被删除三种成因都合流到这里，响应不可区分（design.md D-3）。
 */
public class TaskNotFoundException extends RuntimeException {

    private final String taskId;

    public TaskNotFoundException(String taskId) {
        super("任务不存在");
        this.taskId = taskId;
    }

    public String taskId() {
        return taskId;
    }
}
