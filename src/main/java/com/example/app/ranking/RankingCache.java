package com.example.app.ranking;

import java.util.List;
import java.util.Optional;

/**
 * add-homepage-data-aggregation（D-4）：榜单缓存端口——自建最小 TTL（300s 可配）；
 * 实现 ConcurrentHashMap + 到期戳；故障注入 = 测试注入抛错实现，实现侧 catch-all 穿透。
 *
 * <p><b>存的是值对象而不是预序列化体</b>（add-typed-controller-responses design D-2 的裁决）：此前
 * {@code get}/{@code put} 走 {@code String}，缓存体就是响应体，HIT 路径直接回吐那串字节。改型之后载荷
 * 是具名视图，端口随之改成传 {@code List<T>}。被明确<b>否决</b>的替代方案是"缓存继续存预序列化 JSON、
 * HIT 时反序列化回 DTO"——那等于把一份旧版本 wire 文本喂给新版本的类型：TTL 300s 的窗口里，先发版进程
 * 写下的串会被后发版进程读出，字段被静默丢弃且不报错，而单实例进程内缓存在重启即空的性质恰好掩盖了它，
 * 换 Redis 那天才会浮现。传值对象则把这条跨版本兼容问题在<b>本变更内</b>消解（缓存里不再有文本）。
 *
 * <p>类型只存在于调用点，缓存本身看不见 {@code T}，因此读侧必须做<b>受检</b>校验（见
 * {@link TtlRankingCache#get(String, Class)}）：同一 key 被两种 {@code type} 读到要抛错，由
 * {@link RankingService} 的 catch-all 按 D-4/D-5 既有语义当作缓存不可用（打点 {@code cache_error} +
 * 穿透直查），而不是把 {@code ClassCastException} 留到序列化阶段或静默少字段。
 */
public interface RankingCache {

    <T> Optional<List<T>> get(String key, Class<T> type);

    void put(String key, List<?> items);

    void invalidateAll();
}
