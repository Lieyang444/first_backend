package com.example.app.city;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * city 包作用域的错误映射（{@code basePackages} 限定，惯例同 {@code RankingApiAdvice}）。
 *
 * <p>只有<b>一个</b> handler 是刻意的：三条失败分支（404、limit 422、分类 422）在
 * {@link CityIssue} 上就是三个常量，形状完全相同，把它们拆成三个 {@code @ExceptionHandler}
 * 需要三个异常类型，而三个类型各自都要重新学会"状态码从哪来"——那正是 spec 用"单一出处"
 * 这句话要堵的东西。一个 handler 读 {@code issue().status()} 与 {@code issue().code()}，
 * 本类里不出现任何状态码字面量，也不出现任何错误码字符串。
 *
 * <p>它也不接 {@code Exception}：真出 {@link IllegalStateException}（JSON 列被改坏）或
 * {@link IllegalArgumentException}（库里有表外分类）时，让 Spring 的默认 500 出口处理。
 * 把 500 也翻成中文两键体会很诱人，但那是"数据坏了"伪装成"你的请求没问题"，
 * 而且会把上面两个信号从监控里抹掉。
 */
@RestControllerAdvice(basePackages = "com.example.app.city")
public class CityApiAdvice {

    @ExceptionHandler(CityRejectException.class)
    public ResponseEntity<CityError> onReject(CityRejectException rejection) {
        CityIssue issue = rejection.issue();
        return ResponseEntity.status(issue.status())
                .body(new CityError(issue.code(), rejection.detail()));
    }
}
