package com.example.app.city;

/**
 * city 域错误体的<b>具名形状</b>：恰两键、固定序 {@code error} → {@code detail}。
 *
 * <p>用 record 而不是 {@code Map.of("error", …, "detail", …)} 的理由不是类型好看，而是
 * <b>键序第一次变得确定</b>：{@code Map.of} 的迭代序带每次 JVM 启动重取的随机盐，同一份代码
 * 两次构建可以给出相反键序（{@code RankingError} 类注记着这条实测）。record 的组件声明序
 * 就是序列化序，{@code CityViewKeySetTest} 把它锁成有序恰等，另有一条"同一请求连打两次逐字节一致"
 * 锁住稳定性本身。
 *
 * <p>两个键名都是小写单词，snake_case 转换后逐字不变，所以本类<b>不</b>挂
 * {@code @JsonNaming}——与 {@code RankingError} 同一条在册路径（该类注释还特别写明
 * {@code CityViews} 那条半包名陷阱在这里不适用，别照抄 import）。挂上一个对结果无影响的注解，
 * 只会让下一个读者多问一句"这里是不是有什么特殊的"。
 */
public record CityError(String error, String detail) {
}
