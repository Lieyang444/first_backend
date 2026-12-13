package com.example.app.ranking;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * add-homepage-data-aggregation（D-8）：每日 02:00（聚合时区）触发。cron 与 zone 都走
 * 配置占位符——测试环境不必关闭调度（02:00 与用例时间无交集且 runDaily 幂等），
 * 生产改窗口只动 yml/env。异常语义在 {@link AggregationService#runDaily()}（不上抛、
 * 经 AlertPort 打点），此处无需 try/catch。
 */
@Component
class RankingScheduler {

    private final AggregationService aggregation;

    RankingScheduler(AggregationService aggregation) {
        this.aggregation = aggregation;
    }

    @Scheduled(cron = "${homepage.aggregation.cron}", zone = "${homepage.aggregation.zone}")
    void daily() {
        aggregation.runDaily();
    }
}
