package com.example.app.task;

/**
 * task 域 404「任务不存在」的<b>具名形状</b>（add-typed-controller-responses §7.2）。
 *
 * <p>键集合与取值出处是 {@code openspec/specs/task/spec.md:230} 那句字面量
 * {@code {"error":"任务不存在","taskId":"<回显值>"}}。组件声明序取 {@code error} → {@code taskId}
 * 即该字面量的顺序，理由与 {@code RankingError} 同一条：改造前这里写的是
 * {@code Map.of("error", …, "taskId", …)}，而 {@code Map.of} 的迭代序带每次 JVM 启动重取的随机盐，
 * <b>不存在可以"保持不变"的旧序</b>（实测证据见 {@code RankingErrorKeySetTest} 类注）；JSON 成员序按
 * RFC 8259 §4 不是语义，所以把它钉成规格字面量的顺序是加固，不是变更。
 *
 * <p><b>这里刻意不做截断</b>：64 码点的回显上限是 {@link TaskApiAdvice} 的既有规则
 * （tasks 4.4 明确划定"64 码点截断逻辑不改"），本类只承担形状；截断后的值由 advice 传进来。
 * 把两条规则放进同一个类型会让"改形状"顺带动到安全上限，判据也得分开才能定位。
 */
public record TaskGone(String error, String taskId) {
}
