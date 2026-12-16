package com.example.app.ranking;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * add-homepage-data-aggregation（D-4）：自建最小 TTL 缓存——不引 Caffeine/spring-cache，
 * 单表 ConcurrentHashMap + 到期戳足够两榜场景（key 基数 = 端点 × limit ≤ 42）。
 * 单实例假设（design 假设 A8）：invalidateAll 只清本进程，多实例广播登记 backlog。
 */
class TtlRankingCache implements RankingCache {

    /**
     * 缓存条目。{@code value} 是 {@link Object} 而不是 {@code String}（design D-2）：装的是
     * {@code List<RankingViews.…>} 这样的值对象列表。泛型参数在这里帮不上忙——{@link #get} 的
     * {@code Class<T>} 只在调用点已知，写进条目类型就等于要求一张表只服务一种类型。
     */
    private record Entry(Object value, long expiresAtNanos) {}

    private final Map<String, Entry> table = new ConcurrentHashMap<>();
    private final long ttlNanos;

    TtlRankingCache(long ttlSeconds) {
        this.ttlNanos = ttlSeconds * 1_000_000_000L;
    }

    @Override
    public <T> Optional<List<T>> get(String key, Class<T> type) {
        Entry entry = table.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAtNanos() < System.nanoTime()) {
            table.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(typed(entry.value(), key, type));
    }

    /**
     * 写入即做不可变拷贝。载荷从不可变的 {@code String} 换成 {@code List} 之后，缓存里第一次出现
     * <b>可被调用方改写的对象</b>：不拷贝的话，任何拿到 {@link #get} 返回值再 {@code add}/{@code sort}
     * 的调用点都会直接污染缓存，而下一请求拿到的就是被污染的那份——这类污染不会有任何异常。
     * {@link List#copyOf} 顺带拒绝 {@code null} 元素，等于把"缓存里有 null 项"这种形状挡在写入侧。
     */
    @Override
    public void put(String key, List<?> items) {
        table.put(key, new Entry(List.copyOf(items), System.nanoTime() + ttlNanos));
    }

    /**
     * 受检读取：{@code type} 只存在于调用点，所以取回时必须核对运行时类型。
     *
     * <p>只查<b>首元素</b>而不是逐项：一个列表由 {@link RankingService} 同一个循环用同一个构造器产出，
     * 逐项检查不会多抓住真实缺陷，却会把一次 O(n) 检查放进每请求的热路径。首元素之外的异形项由
     * 序列化阶段暴露，而那条路径上 {@code RankingWireGoldenTest} 的逐字节快照会红。
     *
     * <p>不符时抛 {@link IllegalStateException} 而不是返回空：调用方 {@link RankingService} 的 catch-all
     * 把它按 D-4/D-5 的既有"缓存不可用"语义处理（打点 + 穿透直查）。返回空的诱惑更大也更危险——它会
     * 让"key 被两种类型读"表现为一次合法 MISS，静默掩盖接线错误。空列表无从校验元素类型，直接给空，
     * 因为 {@code List<Object>} 转 {@code List<T>} 在零元素时不可能产生错误的 {@code T}。
     */
    @SuppressWarnings("unchecked")
    private static <T> List<T> typed(Object stored, String key, Class<T> type) {
        if (!(stored instanceof List<?> items)) {
            throw new IllegalStateException("榜单缓存条目 " + key + " 里不是列表，实得 "
                    + stored.getClass().getName());
        }
        if (items.isEmpty()) {
            return List.of();
        }
        Object first = items.get(0);
        if (!type.isInstance(first)) {
            throw new IllegalStateException("榜单缓存条目 " + key + " 的元素是 "
                    + (first == null ? "null" : first.getClass().getName())
                    + "，与调用方声明的 " + type.getName() + " 不符");
        }
        return (List<T>) items;
    }

    @Override
    public void invalidateAll() {
        table.clear();
    }
}
