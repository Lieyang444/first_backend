package com.example.app.ranking;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * add-homepage-data-aggregation（D-2）：日统计仓储端口（ADR-0002 模式），Jdbc 实现在 GREEN 提供。
 * 窗口一律 [fromInclusive, toExclusive) 的 Instant——日界换算归服务（时区可测），SQL 只做过滤。
 */
public interface StatsRepository {

    record DailyStat(String entityType, long entityId, LocalDate statDate, long views) {}

    /** 按 (entity_type='guide', entity_id, 给定 UTC 窗口) 聚合 page_view_events。 */
    List<DailyStat> countGuideViewsBetween(Instant from, Instant to);

    /** 幂等写入方式：按日 delete+insert，不许累加（规格 §4）。 */
    void deleteDay(LocalDate statDate);

    void insertDay(LocalDate statDate, List<DailyStat> rows);

    long count();
}
