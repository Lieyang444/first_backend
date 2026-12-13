package com.example.app.ranking;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * add-homepage-data-aggregation（D-2）：推荐位仓储端口。findEffective 有意返回同位冲突的
 * 全部行——冲突取 max(id) 是覆盖算法的确定性规则，归 `RankingOverlay` 单点裁决。
 */
public interface RecommendSlotRepository {

    /** page+slotKey+enabled+start_at<=now<end_at 的全部行，按 position、id 升序。 */
    List<RecommendSlot> findEffective(String page, String slotKey, Instant now);

    List<RecommendSlot> findByPage(String page);

    Optional<RecommendSlot> findById(long id);

    long insert(RecommendSlot slot);

    void update(RecommendSlot slot);

    void deleteById(long id);

    long count();

    /** item_type 分型存在性（join D-7 占位域表 spot/posts）。 */
    boolean itemExists(String itemType, long itemId);
}
