package com.example.app.ranking;

import java.util.Optional;

/**
 * add-homepage-data-aggregation（D-4）：榜单缓存端口——自建最小 TTL（300s 可配）；
 * 实现 ConcurrentHashMap + 到期戳；故障注入 = 测试注入抛错实现，实现侧 catch-all 穿透。
 */
public interface RankingCache {

    Optional<String> get(String key);

    void put(String key, String value);

    void invalidateAll();
}
