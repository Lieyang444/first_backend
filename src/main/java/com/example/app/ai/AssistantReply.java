package com.example.app.ai;

/**
 * add-typed-controller-responses §3.2：{@code GET /api/assistant/ping} <b>成功态</b>的唯一对外形状。
 *
 * <p>取代原先的 {@code ResponseEntity<Map<String,String>> + Map.of("reply", ...)}。病灶不是"用了 Map"
 * 这个写法，而是"这条端点的键集合不由任何编译期产物保证"：今天往那个 {@code Map.of} 里多塞一个键，
 * 全仓没有一处会红（{@code AssistantEnabledHttpTest} 用的是 {@code contains} 式断言）。类型化之后，
 * 组件清单就是契约，加字段必须改这个 record，而 {@code ResponseSurfaceArchitectureTest} 按包白名单
 * 只认 {@code ai → {AssistantReply, AssistantDisabled}}。
 *
 * <p>组件名 {@code reply} 即 wire 键名，无需 {@code @JsonNaming}：单小写词在 camelCase 与 snake_case
 * 下同形。这也是本域刻意不引入命名注解的原因——多一个注解就多一处"从 {@code com.fasterxml} 导入
 * 导致静默失效"的机会（该事故在 {@code AuthDtos} 类注里有完整记录，Jackson 3 的 databind 包名是
 * {@code tools.jackson}）。
 */
public record AssistantReply(String reply) {
}
