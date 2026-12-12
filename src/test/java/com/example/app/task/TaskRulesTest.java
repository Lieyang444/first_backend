package com.example.app.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * change: add-task-management —— 领域规则单元测试（不启 Spring 容器）。
 * 覆盖 spec「标题长度下限校验」「任务数据模型」「创建任务」三节里的纯规则面：
 * 标题长度、优先级枚举、截止日期格式、标签归一化。
 */
class TaskRulesTest {

    // ---------- title ----------

    @Test
    void titleTrimmedAndAcceptedAtLowerBound() {
        assertThat(TaskRules.title("   整理季度复盘材料并归档   ")).isEqualTo("整理季度复盘材料并归档");
        assertThat(TaskRules.title("一二三四五六七八九十")).isEqualTo("一二三四五六七八九十");
    }

    @Test
    void titleShorterThanTenCharsReportsLowerBoundAndActualLength() {
        assertThatThrownBy(() -> TaskRules.title("整理季度复盘材料"))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("title");
                    // 文案须同时给出下限 10 与当前字符数 8，便于前端直接展示
                    assertThat(e.message()).contains("10").contains("8");
                });
    }

    @Test
    void titleLengthCountedAfterTrimming() {
        assertThatThrownBy(() -> TaskRules.title("   短标题   "))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("title");
                    assertThat(e.message()).contains("3");
                });
    }

    @Test
    void blankTitleRejected() {
        assertThatThrownBy(() -> TaskRules.title(null))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("title"));
        assertThatThrownBy(() -> TaskRules.title("   "))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("title"));
    }

    @Test
    void titleLongerThanTwoHundredRejected() {
        String tooLong = "标".repeat(201);
        assertThatThrownBy(() -> TaskRules.title(tooLong))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("title");
                    assertThat(e.message()).contains("200").contains("201");
                });
    }

    // ---------- priority ----------

    @Test
    void priorityAcceptsOnlyExactUppercaseEnumNames() {
        assertThat(TaskRules.priority("LOW")).isEqualTo(TaskPriority.LOW);
        assertThat(TaskRules.priority("MEDIUM")).isEqualTo(TaskPriority.MEDIUM);
        assertThat(TaskRules.priority("HIGH")).isEqualTo(TaskPriority.HIGH);
    }

    @Test
    void priorityRejectsLowercaseUnknownAndNull() {
        for (String bad : List.of("low", "High", "URGENT", "")) {
            assertThatThrownBy(() -> TaskRules.priority(bad))
                    .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("priority"));
        }
        assertThatThrownBy(() -> TaskRules.priority(null))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("priority"));
    }

    // ---------- dueDate ----------

    @Test
    void dueDateParsesIsoNaturalDayIncludingPastDates() {
        assertThat(TaskRules.dueDate("2020-01-31")).isEqualTo(LocalDate.of(2020, 1, 31));
        assertThat(TaskRules.dueDate("2099-12-31")).isEqualTo(LocalDate.of(2099, 12, 31));
    }

    @Test
    void dueDateRejectsMalformedOrImpossibleDates() {
        for (String bad : List.of("2026-1-3", "2026/01/03", "2026-13-01", "2026-02-30", "2026-01-03T00:00:00", "abc")) {
            assertThatThrownBy(() -> TaskRules.dueDate(bad))
                    .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("dueDate"));
        }
    }

    // ---------- tags ----------

    @Test
    void tagsTrimmedDedupedKeepingFirstSeenOrder() {
        assertThat(TaskRules.tags(List.of(" 工作 ", "工作", "", "  ", "私人")))
                .containsExactly("工作", "私人");
    }

    @Test
    void tagsEmptyInputYieldsEmptyList() {
        assertThat(TaskRules.tags(List.of())).isEmpty();
        assertThat(TaskRules.tags(null)).isEmpty();
    }

    @Test
    void tagsCountLimitedToTen() {
        List<String> eleventh = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");
        assertThatThrownBy(() -> TaskRules.tags(eleventh))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("tags");
                    assertThat(e.message()).contains("10");
                });
    }

    @Test
    void singleTagLimitedToTwentyCharsAfterTrimming() {
        assertThat(TaskRules.tags(List.of("标".repeat(20)))).hasSize(1);
        assertThatThrownBy(() -> TaskRules.tags(List.of(" " + "标".repeat(21) + " ")))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("tags");
                    assertThat(e.message()).contains("20").contains("21");
                });
    }

    // ---------- 度量口径（spec「字段度量口径（字符与空白）」） ----------

    @Test
    void titleLengthCountsCodePointsNotUtf16Units() {
        // 9 个码点、11 个 UTF-16 代码单元：按码点应报「当前 9 个」并按下限拒绝
        assertThatThrownBy(() -> TaskRules.title("任务😀😀清单测试用"))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("title");
                    assertThat(e.message()).contains("当前 9 个");
                });
        // 10 个码点、11 个代码单元：按码点恰好达到下限，应通过
        assertThat(TaskRules.title("任务标题清单测试😀用")).isEqualTo("任务标题清单测试😀用");
    }

    @Test
    void titleStripsIdeographicSpaceButKeepsNonBreakingSpace() {
        // U+3000 全角空格属于 Character#isWhitespace，去后为 3 个字符
        assertThatThrownBy(() -> TaskRules.title("\u3000短标题\u3000"))
                .isInstanceOfSatisfying(TaskFieldException.class,
                        e -> assertThat(e.message()).contains("当前 3 个"));
        // U+00A0 不换行空格不属于 Character#isWhitespace，两端保留后为 5 个字符
        assertThatThrownBy(() -> TaskRules.title("\u00A0短标题\u00A0"))
                .isInstanceOfSatisfying(TaskFieldException.class,
                        e -> assertThat(e.message()).contains("当前 5 个"));
    }

    @Test
    void tagLengthCountsCodePointsNotUtf16Units() {
        // 19 个码点、20 个代码单元：按码点未越界
        assertThat(TaskRules.tags(List.of("标".repeat(18) + "😀"))).hasSize(1);
        assertThatThrownBy(() -> TaskRules.tags(List.of("标".repeat(20) + "😀")))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("tags");
                    assertThat(e.message()).contains("当前 21 个");
                });
    }

    @Test
    void tagRejectsEmbeddedControlCharacters() {
        assertThatThrownBy(() -> TaskRules.tags(List.of("标签\nA")))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("tags"));
        assertThatThrownBy(() -> TaskRules.tags(List.of("标签\tA")))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("tags"));
    }

    // ---------- 标签计数口径：归一化之后 ----------

    @Test
    void tagCountIsJudgedAfterNormalizationNotOnRawSize() {
        // 原始 11 项，去空白与去重后只剩 2 项：按归一化后计数应通过
        List<String> raw = List.of("工作", " 工作 ", "工作", "", "  ", "私人", "私人", "工作", "", " 私人 ", "工作");
        assertThat(TaskRules.tags(raw)).containsExactly("工作", "私人");
    }

    @Test
    void tagCountMessageReportsNormalizedSize() {
        // 12 项里含重复，归一化后 11 项：文案里的当前计数应为归一化后的 11
        List<String> raw = java.util.stream.IntStream.rangeClosed(1, 11).mapToObj(i -> "标签" + i)
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        raw.add("标签1");
        assertThatThrownBy(() -> TaskRules.tags(raw))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> {
                    assertThat(e.field()).isEqualTo("tags");
                    assertThat(e.message()).contains("当前 11 个");
                });
    }

    @Test
    void rawTagArrayBeyondHardCapIsRejectedBeforeNormalization() {
        List<String> huge = java.util.stream.IntStream.rangeClosed(0, 1000)
                .mapToObj(i -> "标签" + i)
                .toList();
        assertThatThrownBy(() -> TaskRules.tags(huge))
                .isInstanceOfSatisfying(TaskFieldException.class, e -> assertThat(e.field()).isEqualTo("tags"));
    }
}
