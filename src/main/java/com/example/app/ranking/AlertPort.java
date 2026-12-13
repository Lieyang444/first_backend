package com.example.app.ranking;

import java.time.LocalDate;

/**
 * add-homepage-data-aggregation（D-5）：告警打点端口——无 actuator 的降级形态，
 * 实现侧为结构化日志（ERROR/WARN KV）；测试经假端口锁调用面（故障注入用 @MockitoBean）。
 */
public interface AlertPort {

    /** 聚合任务失败；consecutiveDays 为连续失败日计数（≥2 实现侧升级日志级别）。 */
    void taskFailed(LocalDate day, int consecutiveDays);

    /** 缓存不可用穿透打点（spec「cache_error 打点存在」）。 */
    void cacheError(String reason);

    /** 生效推荐位的实体 join miss（脏位跳过补位）。 */
    void dirtySlot(long slotId);
}
