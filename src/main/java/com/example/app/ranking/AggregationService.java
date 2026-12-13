package com.example.app.ranking;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * add-homepage-data-aggregation（D-9/D-10）：每日聚合服务。
 * 日界换算归本服务（ZoneId 注入，Asia/Shanghai），仓储只接受 Instant 窗口；
 * 写入按日 delete+insert 幂等；失败经 AlertPort 上报并做连续失败计数。
 * 实现于 GREEN 2.4 提供。
 */
public class AggregationService {

    private static final Logger log = LoggerFactory.getLogger(AggregationService.class);

    /** 回算深度：T-1..T-8，覆盖迟到事件与改判窗口（design D-10）。 */
    static final int BACKFILL_DAYS = 8;

    /** 连续失败日计数：跨 runDaily 驻留于实例（单实例假设 A8），成功即复位。 */
    private int consecutiveFailures;

    private final StatsRepository stats;
    private final RankingCache cache;
    private final AlertPort alerts;
    private final Clock clock;
    private final ZoneId zone;

    public AggregationService(StatsRepository stats, RankingCache cache, AlertPort alerts,
                              Clock clock, ZoneId zone) {
        this.stats = stats;
        this.cache = cache;
        this.alerts = alerts;
        this.clock = clock;
        this.zone = zone;
    }

    /**
     * 定时入口：逐日回算 T-1..T-8（升序，「delete:12-12, delete:12-11, …」锁于测试）。
     * 任一日起失败即中止本轮并只打一次 taskFailed（告警降噪：一次运行一个信号），
     * 连续计数跨运行累加；全轮成功才复位计数并失效两榜缓存（数据新鲜度）。
     */
    public void runDaily() {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate target = null;
        try {
            for (int backfill = 1; backfill <= BACKFILL_DAYS; backfill++) {
                target = today.minusDays(backfill);
                runForDate(target);
            }
            consecutiveFailures = 0;
            cache.invalidateAll();
        } catch (RuntimeException e) {
            consecutiveFailures++;
            alerts.taskFailed(target, consecutiveFailures);
            log.warn("homepage aggregation run aborted at day={} after {} consecutive failures",
                    target, consecutiveFailures, e);
        }
    }

    /**
     * 可测入口：聚合指定 statDate。窗口 = [zone 下当日 00:00, 次日 00:00) 右开
     * （跨 UTC 日界由 Instant 换算承载，这正是日界归服务而非归 SQL 的原因）；
     * 写入 delete+insert 且 count 先行——双跑逐行一致由仓储幂等键与 delete 全清共同保证。
     */
    public void runForDate(LocalDate statDate) {
        Instant from = statDate.atStartOfDay(zone).toInstant();
        Instant to = statDate.plusDays(1).atStartOfDay(zone).toInstant();
        List<StatsRepository.DailyStat> rows = stats.countGuideViewsBetween(from, to);
        stats.deleteDay(statDate);
        stats.insertDay(statDate, rows);
    }
}
