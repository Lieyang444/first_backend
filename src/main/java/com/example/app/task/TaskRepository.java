package com.example.app.task;

import java.util.List;
import java.util.Optional;

/**
 * 任务仓储端口。change: add-task-management 只提供内存实现（design.md D-1）；
 * 后续接入数据库时新增实现替换即可，HTTP 层与 spec 不动。
 */
public interface TaskRepository {

    Task save(Task task);

    Optional<Task> findById(String taskId);

    List<Task> findAll();

    /** @return true 表示确实删掉了一个任务，false 表示该 id 本就不存在 */
    boolean delete(String taskId);

    /** 仅供测试清理状态使用。 */
    void deleteAll();
}
