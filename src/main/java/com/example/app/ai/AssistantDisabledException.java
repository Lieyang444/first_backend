package com.example.app.ai;

/**
 * add-typed-controller-responses §3.2：助手未启用（容器内无 {@code ChatModel} bean）。
 *
 * <p>刻意<b>不带</b>消息与 cause：本类型的唯一出路是 {@link AssistantApiAdvice} 映射成的固定体
 * {@link AssistantDisabled#DISABLED}，任何携带进来的文本要么被丢弃（那是死字段），要么泄漏到线上
 * （装配诊断文本可能含配置键名，不该对外说）。同族的 {@link com.example.app.ranking.SlotNotFoundException}
 * 携带 {@code getMessage()} 是因为它的 404 体本就要把资源标识回显给调用方，语义不同。
 *
 * <p>未启用不是故障而是<b>预期的降级态</b>（{@code TECH_SELECTION} B6：CI 缺省 {@code chat=none}），
 * 之所以走异常而不是继续用 {@code Optional} 在控制器里分支，见 {@code design.md} D-2：那样
 * {@code ping()} 的返回类型就得是"成功或失败"的联合形状，守卫要么豁免它、要么逼出一个 sealed
 * interface 加 springdoc oneOf 的未验证组合。
 */
public class AssistantDisabledException extends RuntimeException {

    /** 栈轨迹对这条唯一有意义的信息（"谁在未启用时调了 ping"）有用，故不关栈。 */
    public AssistantDisabledException() {
        super("assistant model not configured");
    }
}
