package com.example.app.ranking;

/**
 * add-homepage-data-aggregation：ranking 包统一校验异常 → 422 {error, detail}
 * （{@link RankingApiAdvice} 映射）。{@code code} 是契约封闭错误码（INVALID_LIMIT /
 * INVALID_POSITION / INVALID_TIME_WINDOW / ITEM_NOT_FOUND / INVALID_SLOT_KEY），
 * detail 为人读中文。与 task 包的 400 {errors:{字段:文案}} 形状有意不同：本单元契约
 * 先于实现冻结在 openapi.yaml（D-3），形状归契约不归框架。
 */
class RankingFieldException extends RuntimeException {

    private final String code;

    RankingFieldException(String code, String detail) {
        super(detail);
        this.code = code;
    }

    String code() {
        return code;
    }
}
