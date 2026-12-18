package com.example.app.city;

import org.springframework.http.HttpStatus;

/**
 * city 域<b>状态码 × 错误码的单一出处</b>（change: add-city-module，spec「错误体为两键记录
 * 且状态码单一出处」）。
 *
 * <p>每个枚举常量同时持有三件事——对外错误码（就是 {@link #name()}，不再另存一份字符串）、
 * HTTP 状态码、给人读的默认中文文案。{@link CityApiAdvice} 因此只有一句
 * {@code ResponseEntity.status(issue.status())}，<b>MUST NOT</b> 各自判码：状态码一旦住在
 * advice 的 handler 里，同一个语义就会因为"从哪个 handler 出去"而拿到不同的 4xx，
 * 而消费侧是按错误码分支的，那种漂移不会让任何一条单 handler 的测试变红。
 *
 * <p>两个 422 而不是两个 400：{@code INVALID_PAYLOAD} 与 {@code UNKNOWN_CATEGORY} 都是
 * "请求语法完全正确、语义不接受"，这正是 422 的定义域；走 400 就等于把它交给 Spring 的
 * 类型转换失败去产生，而那条路的错误体是框架默认的
 * {@code {timestamp,status,error,path,…}} 一族，形状与键序都不受本域控制
 * （{@code contracts/city.openapi.yaml} 把 {@code limit} 声明为 {@code type: string} 就是为了
 * 不给框架这个机会）。
 *
 * <p>{@code CITY_NOT_FOUND} 的文案是<b>固定</b>的、不含收到的 slug：spec 要求"从未存在的 slug"
 * 与"格式非法的 slug"返回逐字节同形的 404，把收到的值拼进 detail 会让两条例子在字节上分叉，
 * 那个差值就是存在性探测的读数计。这条在 {@code CityServiceTest} 与 {@code CityApiHttpTest}
 * 各有一道锁。
 */
public enum CityIssue {

    CITY_NOT_FOUND(HttpStatus.NOT_FOUND, "未找到该城市"),
    INVALID_PAYLOAD(HttpStatus.UNPROCESSABLE_ENTITY, "limit 必须是 1..50 的整数"),
    UNKNOWN_CATEGORY(HttpStatus.UNPROCESSABLE_ENTITY, "未知的城市分类，合法值见接口文档");

    private final HttpStatus status;
    private final String detail;

    CityIssue(HttpStatus status, String detail) {
        this.status = status;
        this.detail = detail;
    }

    /** 对外错误码，与常量名逐字相同。 */
    public String code() {
        return name();
    }

    public HttpStatus status() {
        return status;
    }

    /** 默认文案。给"没有收到具体值可报告"的场合用（今天只有 404）。 */
    public String detail() {
        return detail;
    }

    /** 同码、带默认文案的拒绝。 */
    public CityRejectException reject() {
        return new CityRejectException(this, detail);
    }

    /**
     * 同码、<b>带上收到原文</b>的拒绝。只给入参类错误用（422 一族）：那是调用方自己发出来的值，
     * 回给它不构成信息泄露，而且没有它调用方无从知道是哪一个参数惹的。
     */
    public CityRejectException reject(String detailWithReceivedValue) {
        return new CityRejectException(this, detailWithReceivedValue);
    }
}
