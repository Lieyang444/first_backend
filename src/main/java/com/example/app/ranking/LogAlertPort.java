package com.example.app.ranking;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * add-homepage-data-aggregation（D-5）：AlertPort 的日志降级实现——本单元无 actuator/告警链
 * （登记 backlog），结构化 KV 日志是运维可检索的最低保证。级别约定：
 * 首次任务失败 WARN、连续 ≥2 日 ERROR（spec「连续失败升级」）、缓存故障 WARN、脏位 WARN。
 */
class LogAlertPort implements AlertPort {

    private static final Logger log = LoggerFactory.getLogger(LogAlertPort.class);

    @Override
    public void taskFailed(LocalDate day, int consecutiveDays) {
        if (consecutiveDays >= 2) {
            log.error("homepage_aggregation_failed day={} consecutive_days={}", day, consecutiveDays);
        } else {
            log.warn("homepage_aggregation_failed day={} consecutive_days={}", day, consecutiveDays);
        }
    }

    @Override
    public void cacheError(String reason) {
        log.warn("homepage_ranking_cache_error reason={}", reason);
    }

    @Override
    public void dirtySlot(long slotId) {
        log.warn("homepage_recommend_slot_dirty slot_id={} (entity join miss, slot skipped)", slotId);
    }
}
