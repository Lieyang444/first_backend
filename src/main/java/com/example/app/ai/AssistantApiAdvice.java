package com.example.app.ai;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * add-typed-controller-responses §3.2：ai 包作用域错误映射，{@code basePackages} 限定，惯例同
 * {@code task}／{@code ranking}／{@code auth} 三个既有 advice。
 *
 * <p><b>本变更在 ai 域只交付 503 这一条</b>，这不是偷懒而是边界：backlog
 * {@code notice-advice-gap-non-auth-domains} 记的是"非 auth 域的 advice 覆盖面不足"这件更大的事，
 * 各域 404／405、ai 模型调用故障（500）此刻仍落 Spring 默认的 {@code {timestamp,status,error,path,
 * message}} 五键体。本类刻意不顺手把 {@code HttpRequestMethodNotSupportedException} 之类一起接住——
 * 那等于在本变更里悄悄做掉另一个 backlog 单元，而它的错误形状从未经过契约评审。
 *
 * <p>无构造依赖，因此不挂 {@code AuthController} 那两条类级条件注解：在缺 ai 配置的上下文里它只是
 * 一个永不触发的 advice，与 {@code RankingApiAdvice} 同形。这也是本变更<b>唯一</b>新增的运行时常驻
 * bean（{@code design.md} 末节），开销只在未启用分支被触发时才发生。
 */
@RestControllerAdvice(basePackages = "com.example.app.ai")
public class AssistantApiAdvice {

    /** 未启用 → 503 + {@link AssistantDisabled#DISABLED}；状态码出处只有这一行。 */
    @ExceptionHandler(AssistantDisabledException.class)
    public ResponseEntity<AssistantDisabled> onDisabled(AssistantDisabledException error) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(AssistantDisabled.DISABLED);
    }
}
