package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.app.ranking.RankingOverlay.Placement;
import com.example.app.ranking.RankingOverlay.Ranked;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;

/**
 * change: add-homepage-data-aggregation —— tasks 1.1，覆盖算法纯单元（D-9 层①②）。
 * spec「推荐位覆盖算法确定且单实现共用」：钉位/去重/顺延/截断、同位冲突 max(id)+WARN、
 * 脏实体跳过补位+WARN、固定种子 200 轮 rank 恒连续。
 * 表驱动跑两遍对应「两榜各跑一遍」：算法只认 id 与顺序（单一实现不因榜单而异），
 * 用偏移实体号段跑两遍即「共用」的直接证据。
 */
class RankingOverlayTest {

    /** 记录 dirtySlot 打点的假端口（D-5 告警降级经端口断言，不依赖日志 appender）。 */
    static final class FakeAlerts implements AlertPort {
        final List<Long> dirtySlots = new ArrayList<>();

        @Override
        public void taskFailed(LocalDate day, int consecutiveDays) {
        }

        @Override
        public void cacheError(String reason) {
        }

        @Override
        public void dirtySlot(long slotId) {
            dirtySlots.add(slotId);
        }
    }

    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void attachAppender() {
        logAppender = new ListAppender<>();
        logAppender.start();
        ((Logger) LoggerFactory.getLogger(RankingOverlay.class)).addAppender(logAppender);
    }

    @AfterEach
    void detachAppender() {
        ((Logger) LoggerFactory.getLogger(RankingOverlay.class)).detachAppender(logAppender);
    }

    static List<Long> auto(String csvPiped, int offset) {
        return Arrays.stream(csvPiped.split("\\|")).map(Long::parseLong).map(v -> v + offset).toList();
    }

    /** placements csv：分号组 `slotId;position;entityId`。 */
    static List<Placement> placements(String csv, int offset) {
        if (csv.isBlank()) {
            return List.of();
        }
        List<Placement> out = new ArrayList<>();
        for (String group : csv.split(",")) {
            String[] p = group.split(";");
            out.add(new Placement(Long.parseLong(p[0]), Integer.parseInt(p[1]), Long.parseLong(p[2]) + offset));
        }
        return out;
    }

    /** 期望串：`11:a,99:e` → 实体:来源，位次即 rank。实体宇宙 = 自然榜全集（editorial join miss 即脏）。 */
    static void assertMatches(String expected, List<Ranked> actual, int offset) {
        String[] want = expected.split(",");
        assertThat(actual).hasSize(want.length);
        for (int i = 0; i < want.length; i++) {
            String[] parts = want[i].split(":");
            assertThat(actual.get(i).entityId()).isEqualTo(Long.parseLong(parts[0]) + offset);
            assertThat(actual.get(i).source()).isEqualTo(parts[1].equals("a") ? "auto" : "editorial");
        }
    }

    // 「默认参数返回合法榜单」「editorial 钉位与顺延无洞」「同位冲突与脏实体确定性」的表驱动执行，两榜各一遍
    @ParameterizedTest(name = "[offset={0}] {1}+{2} limit={3} → {4}")
    @CsvSource({
        // 含逗号的 placements/expected 用单引号成列（CsvSource 默认逗号分列）
        // spec 场景「editorial 钉位与顺延无洞」：position=3 钉住自然榜第 7 名实体
        "0, 11|12|13|14|15|16|99|17|18, 5;3;99, 10, '11:a,12:a,99:e,13:a,14:a,15:a,16:a,17:a,18:a'",
        // 截断：limit=3
        "0, 11|12|13|14|15|16|99|17|18, 5;3;99, 3, '11:a,12:a,99:e'",
        // 钉位超出 limit：被截掉，自然榜原样
        "0, 11|12|13|14|15|16|99|17|18, 5;8;99, 3, '11:a,12:a,13:a'",
        // 钉位在第 1 名，全体顺延（钉住实体在自然榜内，去重后只出现在钉位）
        "0, 11|12|13|14|15|16|17|99|18, 7;1;17, 10, '17:e,11:a,12:a,13:a,14:a,15:a,16:a,99:a,18:a'",
        // 脏实体（实体宇宙=自然榜全集，777 join miss）：跳过补位，rank 连续
        "0, 11|12|13|14|15|16|99|17|18, 9;2;777, 10, '11:a,12:a,13:a,14:a,15:a,16:a,99:a,17:a,18:a'",
        // 双 editorial 钉位
        "0, 11|12|13|14|15|16|99|18, '5;2;99,7;4;16', 10, '11:a,99:e,12:a,16:e,13:a,14:a,15:a,18:a'",
        // hot-posts 号段再跑一遍（同一实现共用证据）
        "1000, 11|12|13|14|15|16|99|17|18, 5;3;99, 10, '11:a,12:a,99:e,13:a,14:a,15:a,16:a,17:a,18:a'",
        "1000, 11|12|13|14|15|16|99|17|18, 9;2;777, 10, '11:a,12:a,13:a,14:a,15:a,16:a,99:a,17:a,18:a'",
    })
    void overlayTable(int offset, String autoCsv, String plCsv, int limit, String expected) {
        List<Long> auto = auto(autoCsv, offset);
        List<Placement> pls = placements(plCsv, offset);
        FakeAlerts alerts = new FakeAlerts();

        List<Ranked> result = RankingOverlay.rank(auto, pls, new HashSet<>(auto), limit, alerts);

        assertMatches(expected, result, offset);
        // 脏实体打点与位序一致（仅脏实体行含 777 号段）
        if (plCsv.contains("777")) {
            assertThat(alerts.dirtySlots).containsExactly(placements(plCsv, offset).get(0).slotId());
        } else {
            assertThat(alerts.dirtySlots).isEmpty();
        }
        // rank 恒连续由「列表序即名次」结构保证；无重复实体：
        assertThat(result.stream().map(Ranked::entityId).distinct()).hasSameSizeAs(result);
    }

    @Test
    void samePositionConflict_takesMaxSlotIdAndLogsWarn() {
        // 同 (slot_key, position) 两条生效：slot 3 与 slot 8 都钉 position=2 → 取 max(id)=8（实体 14）
        List<Long> auto = List.of(11L, 12L, 13L, 14L, 15L);
        List<Placement> pls = List.of(new Placement(3, 2, 12), new Placement(8, 2, 14));

        List<Ranked> result = RankingOverlay.rank(auto, pls, new HashSet<>(auto), 10, new FakeAlerts());

        assertMatches("11:a,14:e,12:a,13:a,15:a", result, 0);
        List<ILoggingEvent> warns = logAppender.list.stream()
                .filter(e -> e.getLevel().toString().equals("WARN"))
                .toList();
        assertThat(warns).as("同位冲突必须出 WARN").hasSize(1);
        assertThat(warns.get(0).getFormattedMessage()).contains("position=2");
    }

    @Test
    void randomized_twoHundredFixedSeedRanks_ranksAlwaysContiguousNoDup() {
        // spec 场景「随机化名次连续性」：固定种子 200 组（jqwik 降级形态，D-9）
        Random random = new Random(42);
        long slotSeq = 0;
        for (int round = 0; round < 200; round++) {
            int autoSize = random.nextInt(31); // 0..30，含空自然榜
            List<Long> auto = new ArrayList<>();
            for (long id = 1; id <= autoSize; id++) {
                auto.add(id);
            }
            java.util.Collections.shuffle(auto, random);
            int placementCount = random.nextInt(6); // 0..5
            List<Placement> pls = new ArrayList<>();
            for (int i = 0; i < placementCount; i++) {
                slotSeq++;
                int position = random.nextInt(20) + 1; // 1..20
                // 一半钉自然榜实体，一半钉宇宙外实体（脏）
                long entity = random.nextBoolean() && autoSize > 0
                        ? auto.get(random.nextInt(autoSize))
                        : 1000 + random.nextInt(50);
                pls.add(new Placement(slotSeq, position, entity));
            }
            int limit = random.nextInt(20) + 1;

            List<Ranked> result = RankingOverlay.rank(auto, pls, new HashSet<>(auto), limit, new FakeAlerts());

            assertThat(result.size())
                    .as("round=%d 输出不超 limit", round)
                    .isLessThanOrEqualTo(limit);
            assertThat(result.stream().map(Ranked::entityId).distinct())
                    .as("round=%d 无重复实体", round)
                    .hasSameSizeAs(result);
            Set<Long> universe = new HashSet<>(auto);
            universe.addAll(pls.stream().map(Placement::entityId).toList());
            assertThat(result.stream().map(Ranked::entityId).toList())
                    .as("round=%d 输出实体全部来自输入宇宙", round)
                    .allMatch(universe::contains);
            assertThat(result.stream().map(Ranked::source).toList())
                    .as("round=%d source 封闭枚举", round)
                    .allMatch(s -> s.equals("auto") || s.equals("editorial"));
        }
    }
}
