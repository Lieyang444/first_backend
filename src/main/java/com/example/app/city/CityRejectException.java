package com.example.app.city;

/**
 * city 域唯一的"请求被拒"信号：它只携带 {@link CityIssue} 与最终 {@code detail} 文案，
 * <b>不携带状态码</b>。
 *
 * <p>状态码刻意不做本类的字段——那样就有两个地方可以声明状态码（这里和 {@link CityIssue}），
 * 而 spec 要求它的出处只有一处。{@link CityApiAdvice} 读的是 {@code issue().status()}。
 *
 * <p>它是 {@link RuntimeException}：{@link CityService} 的校验分支用抛而不是返回
 * {@code Result} 包装，因为两条读路径的每一个失败分支都要同一个出口（advice），
 * 用返回值会让 controller 为每个端点重复写一遍分诊。
 */
public class CityRejectException extends RuntimeException {

    private final CityIssue issue;
    private final String detail;

    CityRejectException(CityIssue issue, String detail) {
        super(detail);
        this.issue = issue;
        this.detail = detail;
    }

    public CityIssue issue() {
        return issue;
    }

    /** 线上 {@code detail} 键的值：要么是三参构造给的原文，要么是 {@link CityIssue#detail()}。 */
    public String detail() {
        return detail;
    }
}
