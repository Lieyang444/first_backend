package com.example.app.ai;

/**
 * add-typed-controller-responses §3.2：ai 域 503 态的唯一对外形状，wire 恰为
 * {@code {"error":"助手未启用"}}。
 *
 * <p>文案是<b>常量</b>而不是从异常消息带上来。原先 {@code Map.of("error","助手未启用")} 把文案与
 * 装配判据写在同一个 lambda 里；类型化后如果文案改由 {@code error.getMessage()} 提供，那么任何一处
 * {@code new AssistantDisabledException("别的话")} 都会直接改掉线上响应体，而这类改动在编译期毫无痕迹。
 * 把文案钉在本类的 {@link #DISABLED} 上，唯一能改它的地方就是这里，改动必然进 diff。
 *
 * <p>键名沿用 {@code error} 不是随手挑的：ai-assistant 规格的三态可区分判据
 * （{@code openspec/specs/ai-assistant/spec.md:18-20}）与既有契约锁都按 {@code {error}} 断，
 * 本变更是"换型不换线"。auth 域用 {@code {error, detail}} 两键，本域刻意<b>不</b>补齐成两键——
 * 多一个键就是扩契约，而那属于契约校正单元，不属本变更。
 */
public record AssistantDisabled(String error) {

    /** 全仓唯一的 503 体实例出处。 */
    public static final AssistantDisabled DISABLED = new AssistantDisabled("助手未启用");
}
