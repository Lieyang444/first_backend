package com.example.app.ranking;

/** 管理端按 id 操作不存在的推荐位 → 404（{@link RankingApiAdvice} 映射）。 */
class SlotNotFoundException extends RuntimeException {

    SlotNotFoundException(long id) {
        super("recommend slot not found: " + id);
    }
}
