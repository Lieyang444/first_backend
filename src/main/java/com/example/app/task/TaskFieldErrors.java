package com.example.app.task;

import java.util.Map;

/**
 * task 域 400（字段级校验失败 / 请求体不可解析）的<b>具名形状</b>（add-typed-controller-responses §7.2）。
 *
 * <p>外壳与改造前逐字节相同：只有一个键 {@code errors}，所以改造前后都是确定的——{@code Map.of} 的
 * 随机盐只在<b>两个及以上键</b>时才影响迭代序（对照 {@code TaskGone} 与 {@code RankingError}，那两个
 * 才有"第一次获得稳定序"的问题）。内层仍是 {@code Map} 而不是 record：{@code errors} 的键是<b>字段名</b>，
 * 是个开放集合（{@code title}／{@code tags}／{@code priority}／{@code dueDate}／{@code body}，将来加校验
 * 字段就加键），把它摊成固定组件等于给校验规则加一次跨层改动。design D-6 因此明确把这件 record 列进
 * 白名单并认定"其内部 Map 不违规"——这条认定在 §4.3 加了组件层递归之后<b>不再自动成立</b>，落地方式见
 * 守卫 {@code ResponseSurfaceArchitectureTest} 的组件层在册豁免清单。
 *
 * <p>内层<b>至多一键</b>是既有事实而不是巧合：{@code TaskRules} 遇首个非法字段即抛
 * （见 {@link TaskApiAdvice#onFieldError} 的方法注），{@code TaskErrorKeySetTest} 把这条钉住了。
 */
public record TaskFieldErrors(Map<String, String> errors) {

    /** 单字段便捷构造；{@code Map.of} 在这里只装一项，迭代序不参与形状。 */
    static TaskFieldErrors of(String field, String message) {
        return new TaskFieldErrors(Map.of(field, message));
    }
}
