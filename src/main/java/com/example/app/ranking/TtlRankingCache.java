package com.example.app.ranking;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * add-homepage-data-aggregation（D-4）：自建最小 TTL 缓存——不引 Caffeine/spring-cache，
 * 单表 ConcurrentHashMap + 到期戳足够两榜场景（key 基数 = 端点 × limit ≤ 42）。
 * 单实例假设（design 假设 A8）：invalidateAll 只清本进程，多实例广播登记 backlog。
 */
class TtlRankingCache implements RankingCache {

    private record Entry(String value, long expiresAtNanos) {}

    private final Map<String, Entry> table = new ConcurrentHashMap<>();
    private final long ttlNanos;

    TtlRankingCache(long ttlSeconds) {
        this.ttlNanos = ttlSeconds * 1_000_000_000L;
    }

    @Override
    public Optional<String> get(String key) {
        Entry entry = table.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAtNanos() < System.nanoTime()) {
            table.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public void put(String key, String value) {
        table.put(key, new Entry(value, System.nanoTime() + ttlNanos));
    }

    @Override
    public void invalidateAll() {
        table.clear();
    }
}
