package com.example.app.ranking;

/**
 * ranking 域错误体的<b>具名形状</b>（add-typed-controller-responses §7.2）。
 *
 * <p>改造前 {@link RankingApiAdvice} 的两个 handler 返回 {@code Map.of("error", …, "detail", …)}。
 * 换成 record 的第一件事不是"类型好看"，而是<b>键序第一次变得确定</b>：{@code Map.of} 的迭代序带每次
 * JVM 启动重取的随机盐，实测同一份代码两次 {@code mvn} 跑出相反结果（证据与完整推理见
 * {@code RankingErrorKeySetTest} 类注），也就是说这两个错误体在改造前<b>从未有过稳定字节序</b>。
 *
 * <p>因此这里的组件声明序 {@code error} → {@code detail} 取的是契约
 * {@code contracts/home-ranking.openapi.yaml} 里 {@code Error} schema 的 {@code required}
 * 与 {@code properties} 顺序，而不是"保持现状"——现状不是一个可保持的东西。这一处与 §5.2/§6.1 的
 * 读接口键序裁决相反并不矛盾：那两处的 wire 是稳定的（走 {@code LinkedHashMap}），所以序的权威只能
 * 是 wire；这里的 wire 不稳定，序的权威就回到契约。线上级判据是 {@code RankingErrorKeySetTest}
 * 的有序恰等断言，改这里会当场红。
 *
 * <p>两个键都是单词小写，不需要 {@code @JsonProperty}（{@code RankingViews} 那条半包名陷阱在这里
 * 不适用，别照抄那个 import）。
 */
public record RankingError(String error, String detail) {
}
