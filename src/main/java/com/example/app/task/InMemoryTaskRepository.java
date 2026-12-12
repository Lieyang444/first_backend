package com.example.app.task;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;

/**
 * 内存实现（design.md D-1）：零新增依赖，代价是进程重启数据清空。
 * 单条读改写由 ConcurrentHashMap 保证线程安全；跨条目事务不提供，当前用例也不需要。
 */
@Repository
public class InMemoryTaskRepository implements TaskRepository {

    private final Map<String, Task> store = new ConcurrentHashMap<>();

    @Override
    public Task save(Task task) {
        store.put(task.taskId(), task);
        return task;
    }

    @Override
    public Optional<Task> findById(String taskId) {
        return Optional.ofNullable(store.get(taskId));
    }

    @Override
    public List<Task> findAll() {
        return List.copyOf(store.values());
    }

    @Override
    public boolean delete(String taskId) {
        return store.remove(taskId) != null;
    }

    @Override
    public void deleteAll() {
        store.clear();
    }
}
