package com.example.app.ranking;

import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * add-homepage-data-aggregation：两榜共用的推荐位覆盖算法（规格 §6「单一实现」）。
 * 纯函数：输入自然榜 id 序 + 生效推荐位 + 实体宇宙，输出 rank=下标+1 的连续结果。
 * 规则（delta spec「覆盖算法确定且单实现共用」）：钉位、剔重、顺延补位、limit 截断、
 * 同位冲突取 max(slotId)+WARN、脏实体（join miss）跳过补位+AlertPort.dirtySlot。
 */
public final class RankingOverlay {

    private static final Logger log = LoggerFactory.getLogger(RankingOverlay.class);

    private RankingOverlay() {
    }

    public record Placement(long slotId, int position, long entityId) {}

    /** source 取字面量 "auto"/"editorial"，与契约封闭枚举零转换。 */
    public record Ranked(long entityId, String source) {}

    /**
     * 确定性裁决序（规格 §6）：①同位冲突按 position 分组取 max(slotId)，每组冲突一条 WARN；
     * ②脏实体（join miss）胜者也不生效，AlertPort.dirtySlot 打点后跳过；③同一实体钉多个
     * 生效位只在最小位次出现一次；④position&gt;limit 的钉位整体不生效且不动自然榜（"被截掉、
     * 自然榜原样"）；⑤自然榜剔除生效钉位实体后按序补位，输出列表序即名次（恒连续）。
     */
    public static List<Ranked> rank(
            List<Long> autoOrdered,
            List<Placement> placements,
            Set<Long> knownEntityIds,
            int limit,
            AlertPort alerts) {
        // ① 同位冲突：max(slotId) 胜，冲突组各出一条 WARN（确定性 = 不依赖行序/时间）
        java.util.Map<Integer, Placement> winners = new java.util.HashMap<>();
        java.util.Map<Integer, Integer> seenAtPosition = new java.util.HashMap<>();
        for (Placement p : placements) {
            seenAtPosition.merge(p.position(), 1, Integer::sum);
            Placement kept = winners.get(p.position());
            if (kept == null || p.slotId() > kept.slotId()) {
                winners.put(p.position(), p);
            }
        }
        seenAtPosition.forEach((position, count) -> {
            if (count > 1) {
                log.warn("recommend slot position conflict {} candidates={} kept_slot_id={}",
                        "position=" + position, count, winners.get(position).slotId());
            }
        });
        // ② 脏实体：join miss 的胜者不生效且打点；③④ 生效钉位 = 非脏 ∧ position<=limit ∧ 实体去重（位次升序）
        java.util.Map<Integer, Long> pinned = new java.util.HashMap<>();
        Set<Long> pinnedEntities = new java.util.HashSet<>();
        winners.entrySet().stream()
                .filter(e -> e.getKey() <= limit)
                .sorted(java.util.Map.Entry.comparingByKey())
                .forEach(e -> {
                    Placement p = e.getValue();
                    if (!knownEntityIds.contains(p.entityId())) {
                        alerts.dirtySlot(p.slotId());
                        return;
                    }
                    if (pinnedEntities.add(p.entityId())) {
                        pinned.put(e.getKey(), p.entityId());
                    }
                });
        // ⑤ 自然榜剔除生效钉位实体后逐位补空，钉位覆写；列表序即名次
        List<Long> autoRemaining = autoOrdered.stream().filter(id -> !pinnedEntities.contains(id)).toList();
        List<Ranked> result = new java.util.ArrayList<>(limit);
        int cursor = 0;
        for (int position = 1; position <= limit; position++) {
            Long entityId = pinned.get(position);
            if (entityId != null) {
                result.add(new Ranked(entityId, "editorial"));
            } else if (cursor < autoRemaining.size()) {
                result.add(new Ranked(autoRemaining.get(cursor++), "auto"));
            }
        }
        return List.copyOf(result);
    }
}
