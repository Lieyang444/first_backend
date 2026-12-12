package com.example.app.task;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 任务字段的领域规则，change: add-task-management。
 * 校验集中在这一处，创建与更新共用同一套规则；失败一律抛 {@link TaskFieldException}，
 * 由 {@link TaskApiAdvice} 统一转成 400 的 {@code {errors:{字段:文案}}}。
 * 不引入 spring-boot-starter-validation：规则只有四条，手写换来文案可控且零新增依赖（design.md D-2）。
 */
public final class TaskRules {

    public static final int TITLE_MIN_LENGTH = 10;
    public static final int TITLE_MAX_LENGTH = 200;
    public static final int TAG_MAX_COUNT = 10;
    public static final int TAG_MAX_LENGTH = 20;
    /** 归一化前先挡掉的原始数组长度，避免单个请求构造超大数组把归一化成本抬起来。 */
    public static final int TAG_MAX_RAW_INPUT = 1000;

    /** 严格模式：月份必须是 01-12、日期必须是该月真实存在的天，且必须补零成 4-2-2 位。 */
    private static final DateTimeFormatter DUE_DATE_FORMAT = new DateTimeFormatterBuilder()
            .appendValue(ChronoField.YEAR, 4, 4, java.time.format.SignStyle.EXCEEDS_PAD)
            .appendLiteral('-')
            .appendValue(ChronoField.MONTH_OF_YEAR, 2, 2, java.time.format.SignStyle.NOT_NEGATIVE)
            .appendLiteral('-')
            .appendValue(ChronoField.DAY_OF_MONTH, 2, 2, java.time.format.SignStyle.NOT_NEGATIVE)
            .toFormatter()
            .withResolverStyle(ResolverStyle.STRICT);

    private TaskRules() {
    }

    /** 标题：去首尾空白（Unicode 口径，含全角空格）后码点数须在 10 到 200 之间，返回去空白后的值。 */
    public static String title(String raw) {
        String stripped = raw == null ? "" : raw.strip();
        if (stripped.isEmpty()) {
            throw new TaskFieldException("title", "任务标题不能为空");
        }
        int length = codePoints(stripped);
        if (length < TITLE_MIN_LENGTH) {
            throw new TaskFieldException("title", "任务标题至少 " + TITLE_MIN_LENGTH
                    + " 个字符，当前 " + length + " 个");
        }
        if (length > TITLE_MAX_LENGTH) {
            throw new TaskFieldException("title", "任务标题最多 " + TITLE_MAX_LENGTH
                    + " 个字符，当前 " + length + " 个");
        }
        return stripped;
    }

    /** 优先级：只接受 LOW/MEDIUM/HIGH 三个大写名，其余（含小写与未知值）一律拒绝。 */
    public static TaskPriority priority(String raw) {
        if (raw != null) {
            for (TaskPriority candidate : TaskPriority.values()) {
                if (candidate.name().equals(raw)) {
                    return candidate;
                }
            }
        }
        throw new TaskFieldException("priority", "任务优先级必须是 LOW、MEDIUM 或 HIGH");
    }

    /** 截止日期：严格解析自然日，不做"必须晚于今天"的校验，也不做时区换算。 */
    public static LocalDate dueDate(String raw) {
        if (raw != null) {
            try {
                return LocalDate.parse(raw, DUE_DATE_FORMAT);
            } catch (DateTimeParseException invalid) {
                throw new TaskFieldException("dueDate", "截止日期格式不合法，应为 YYYY-MM-DD（如 2026-12-31）");
            }
        }
        throw new TaskFieldException("dueDate", "截止日期格式不合法，应为 YYYY-MM-DD（如 2026-12-31）");
    }

    /**
     * 标签：逐项去空白（Unicode 口径）→ 丢弃空白项 → 按首次出现顺序去重 → 逐项长度校验 → 项数校验。
     * 数量与长度上限都在归一化之后判定，所以「11 项去重后剩 2 项」是合法的。
     * 归一化之前只对原始长度做 {@link #TAG_MAX_RAW_INPUT} 的硬上限保护。
     */
    public static List<String> tags(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        if (raw.size() > TAG_MAX_RAW_INPUT) {
            throw new TaskFieldException("tags",
                    "标签最多 " + TAG_MAX_COUNT + " 个，提交的 " + raw.size() + " 项已超出可处理范围");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String tag : raw) {
            if (tag == null) {
                continue;
            }
            String stripped = tag.strip();
            if (stripped.isEmpty()) {
                continue;
            }
            int length = codePoints(stripped);
            if (length > TAG_MAX_LENGTH) {
                throw new TaskFieldException("tags", "单个标签最多 " + TAG_MAX_LENGTH
                        + " 个字符，当前 " + length + " 个");
            }
            if (containsControlCharacter(stripped)) {
                throw new TaskFieldException("tags", "标签不能包含换行、制表符等控制字符");
            }
            unique.add(stripped);
        }
        if (unique.size() > TAG_MAX_COUNT) {
            throw new TaskFieldException("tags",
                    "标签最多 " + TAG_MAX_COUNT + " 个，当前 " + unique.size() + " 个");
        }
        return List.copyOf(unique);
    }

    /** 度量口径（spec「字段度量口径（字符与空白）」）：一个字符 = 一个 Unicode 码点。 */
    private static int codePoints(String value) {
        return value.codePointCount(0, value.length());
    }

    /** 是否含 ISO 控制字符（如换行、制表符），防标签携带可用于伪造日志或终端转义的字符。 */
    private static boolean containsControlCharacter(String value) {
        return value.chars().anyMatch(Character::isISOControl);
    }
}
