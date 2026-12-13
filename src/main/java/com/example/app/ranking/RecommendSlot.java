package com.example.app.ranking;

import java.time.Instant;

/**
 * add-homepage-data-aggregation：recommend_slots 行视图（规格 §4 列一一映射；
 * 管理 API 入参不含 id/updated_at，出参含）。
 */
public record RecommendSlot(
        Long id,
        String page,
        String slotKey,
        String itemType,
        long itemId,
        int position,
        Instant startAt,
        Instant endAt,
        boolean enabled,
        Instant updatedAt) {}
