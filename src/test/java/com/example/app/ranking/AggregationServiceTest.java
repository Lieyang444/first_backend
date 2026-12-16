package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.example.app.ranking.StatsRepository.DailyStat;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * change: add-homepage-data-aggregation —— tasks 1.2，聚合口径纯单元（D-8/D-9 层①）。
 * 锁三件事：① 幂等 = 按日 delete+insert 序列 + 双跑逐行一致（fake repo 断言）；
 * ② 窗口口径 = 日窗口 [zoneDayStart(d), zoneDayStart(d+1)) 精确到 Instant（Asia/Shanghai
 * 跨 UTC 日界），回算覆盖 T-1..T-8 且任何窗口不得触碰 T 日（「T 日不纳入/跨日分布」的
 * 服务侧锁）；③ 失败打点经 AlertPort.taskFailed 且连续计数升级（跨日失败升级见 CacheAndAlertTest）。
 * 多 guide 求和属读侧 SQL join，锁在 HomeRankingHttpTest（1.3）——记录于 1.7 证据（偏离说明）。
 */
class AggregationServiceTest {

    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    /** 固定「今天」= 2026-12-13（聚合时区），任务时刻 02:00 本地 = 前一日 18:00 UTC。 */
    static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-12T18:00:00Z"), ZONE);

    /** 记录调用序列与状态的假仓储：窗口 Instant 边界、delete/insert 顺序、落库行。 */
    static final class FakeStatsRepository implements StatsRepository {
        final List<String> callSequence = new ArrayList<>();
        final List<Instant[]> windows = new ArrayList<>();
        final Map<LocalDate, List<DailyStat>> stored = new HashMap<>();
        List<DailyStat> canned = List.of();
        RuntimeException failWith;

        @Override
        public List<DailyStat> countGuideViewsBetween(Instant from, Instant to) {
            callSequence.add("count");
            windows.add(new Instant[] {from, to});
            if (failWith != null) {
                throw failWith;
            }
            return canned;
        }

        @Override
        public void deleteDay(LocalDate statDate) {
            callSequence.add("delete:" + statDate);
            stored.remove(statDate);
        }

        @Override
        public void insertDay(LocalDate statDate, List<DailyStat> rows) {
            callSequence.add("insert:" + statDate);
            // 逐行一致断言用快照（防御性拷贝 + 行序敏感）
            stored.put(statDate, List.copyOf(rows));
        }

        @Override
        public long count() {
            return stored.values().stream().mapToLong(List::size).sum();
        }
    }

    static final class FakeCache implements RankingCache {
        int invalidateCount;

        // 两个方法体本就返回空/什么都不做，改动只在形参表（add-typed-controller-responses §5.6）。
        @Override
        public <T> java.util.Optional<List<T>> get(String key, Class<T> type) {
            return java.util.Optional.empty();
        }

        @Override
        public void put(String key, List<?> items) {
        }

        @Override
        public void invalidateAll() {
            invalidateCount++;
        }
    }

    static final class FakeAlerts implements AlertPort {
        final List<String> taskFailures = new ArrayList<>();

        @Override
        public void taskFailed(LocalDate day, int consecutiveDays) {
            taskFailures.add(day + "/" + consecutiveDays);
        }

        @Override
        public void cacheError(String reason) {
        }

        @Override
        public void dirtySlot(long slotId) {
        }
    }

    static List<DailyStat> rowsOn(LocalDate d) {
        return List.of(
                new DailyStat("guide", 11, d, 5),
                new DailyStat("guide", 12, d, 9));
    }

    static Instant dayStart(LocalDate d) {
        return d.atStartOfDay(ZONE).toInstant();
    }

    static AggregationService service(FakeStatsRepository repo, FakeCache cache, FakeAlerts alerts) {
        return new AggregationService(repo, cache, alerts, CLOCK, ZONE);
    }

    @Test
    void runForDate_deletesThenInserts_dayWindowInAggregationZone() {
        FakeStatsRepository repo = new FakeStatsRepository();
        LocalDate target = LocalDate.of(2026, 12, 12);
        repo.canned = rowsOn(target);

        service(repo, new FakeCache(), new FakeAlerts()).runForDate(target);

        assertThat(repo.callSequence)
                .as("delete+insert 成对且 delete 先行（幂等写入方式，规格 §4）")
                .containsExactly("count", "delete:2026-12-12", "insert:2026-12-12");
        Instant[] window = repo.windows.get(0);
        assertThat(window[0])
                .as("窗口起 = Asia/Shanghai 当日 00:00（本地日界，非 UTC 日界）")
                .isEqualTo(Instant.parse("2026-12-11T16:00:00Z"));
        assertThat(window[1])
                .as("窗口止 = 次日 00:00 本地，右开")
                .isEqualTo(Instant.parse("2026-12-12T16:00:00Z"));
        assertThat(repo.stored.get(target)).containsExactlyElementsOf(rowsOn(target));
    }

    @Test
    void runForDate_doubleRun_rowForIdenticalAndNoExtraRows() {
        FakeStatsRepository repo = new FakeStatsRepository();
        LocalDate target = LocalDate.of(2026, 12, 12);
        repo.canned = rowsOn(target);
        AggregationService service = service(repo, new FakeCache(), new FakeAlerts());

        service.runForDate(target);
        List<DailyStat> afterFirst = List.copyOf(repo.stored.get(target));
        long rowsAfterFirst = repo.count();

        service.runForDate(target); // 双跑：逐行一致、行数不变、无累加

        assertThat(repo.stored.get(target)).containsExactlyElementsOf(afterFirst);
        assertThat(repo.count()).isEqualTo(rowsAfterFirst);
        assertThat(repo.callSequence).containsExactly(
                "count", "delete:2026-12-12", "insert:2026-12-12",
                "count", "delete:2026-12-12", "insert:2026-12-12");
    }

    @Test
    void runDaily_backfillsTMinusOneToEight_andNeverTouchesToday() {
        FakeStatsRepository repo = new FakeStatsRepository();

        service(repo, new FakeCache(), new FakeAlerts()).runDaily();

        List<String> deletes = repo.callSequence.stream().filter(c -> c.startsWith("delete:")).toList();
        assertThat(deletes)
                .as("回算 T-1..T-8 共 8 日（今天=2026-12-13）")
                .containsExactly(
                        "delete:2026-12-12", "delete:2026-12-11", "delete:2026-12-10", "delete:2026-12-09",
                        "delete:2026-12-08", "delete:2026-12-07", "delete:2026-12-06", "delete:2026-12-05");
        assertThat(repo.windows)
                .as("任何窗口右界 ≤ T 日 00:00 本地 → T 日事件永不纳入")
                .allSatisfy(w -> assertThat(w[1]).isBeforeOrEqualTo(dayStart(LocalDate.of(2026, 12, 13))));
    }

    @Test
    void runDaily_success_invalidatesRankingCache() {
        FakeStatsRepository repo = new FakeStatsRepository();
        FakeCache cache = new FakeCache();

        service(repo, cache, new FakeAlerts()).runDaily();

        assertThat(cache.invalidateCount)
                .as("聚合成功即失效两榜缓存（数据新鲜度）")
                .isEqualTo(1);
    }

    @Test
    void runDaily_failure_alertsOnceWithConsecutiveCountAndSurvives() {
        FakeStatsRepository repo = new FakeStatsRepository();
        repo.failWith = new RuntimeException("db down");
        FakeAlerts alerts = new FakeAlerts();
        AggregationService service = service(repo, new FakeCache(), alerts);

        assertThatCode(() -> service.runDaily()).doesNotThrowAnyException();
        assertThat(alerts.taskFailures).containsExactly("2026-12-12/1");

        service.runDaily(); // 连续第二日失败 → 计数升级（spec「连续失败升级」）
        assertThat(alerts.taskFailures).containsExactly("2026-12-12/1", "2026-12-12/2");

        repo.failWith = null; // 成功后计数复位
        service.runDaily();
        repo.failWith = new RuntimeException("db down"); // 复位后再失败 → 计数从 1 重启，而非累到 3
        service.runDaily();
        assertThat(alerts.taskFailures).containsExactly("2026-12-12/1", "2026-12-12/2", "2026-12-12/1");
    }
}
