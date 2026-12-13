package com.example.app.ranking;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * add-homepage-data-aggregation（D-2/D-4/D-8）：ranking 包装配集中点。端口实现全部
 * 经 @Bean 显式注册（实现类不带 stereotype：包内一眼可辨"谁被装配"，测试 @MockitoBean
 * 的替换目标也清晰）。聚合时区与 cron 出自 application.yml `homepage.aggregation.*`，
 * 假设 A6 把自然日口径钉死在 Asia/Shanghai。
 */
@Configuration
@EnableScheduling
public class RankingConfig {

    @Bean
    StatsRepository statsRepository(JdbcTemplate jdbc) {
        return new JdbcStatsRepository(jdbc);
    }

    @Bean
    RecommendSlotRepository recommendSlotRepository(JdbcTemplate jdbc) {
        return new JdbcRecommendSlotRepository(jdbc);
    }

    @Bean
    RankingQueryRepository rankingQueryRepository(JdbcTemplate jdbc) {
        return new JdbcRankingQueryRepository(jdbc);
    }

    @Bean
    RankingCache rankingCache(@Value("${homepage.cache.ttl-seconds:300}") long ttlSeconds) {
        return new TtlRankingCache(ttlSeconds);
    }

    @Bean
    AlertPort alertPort() {
        return new LogAlertPort();
    }

    @Bean
    ZoneId aggregationZone(@Value("${homepage.aggregation.zone:Asia/Shanghai}") String zone) {
        return ZoneId.of(zone);
    }

    @Bean
    Clock rankingClock(ZoneId aggregationZone) {
        return Clock.system(aggregationZone);
    }

    @Bean
    AggregationService aggregationService(StatsRepository statsRepository, RankingCache rankingCache,
                                          AlertPort alertPort, Clock rankingClock, ZoneId aggregationZone) {
        return new AggregationService(statsRepository, rankingCache, alertPort, rankingClock, aggregationZone);
    }

    /**
     * 管理端 token 绑定序：显式配置属性优先，回退系统环境变量 ADMIN_API_TOKEN
     * （宽松绑定的手工形态——env 无法直接映射 homepage.admin.api-token）；两皆缺位
     * 得到空串 → filter fail-closed。
     */
    @Bean
    FilterRegistrationBean<AdminAuthFilter> adminAuthFilter(
            @Value("${homepage.admin.api-token:${ADMIN_API_TOKEN:}}") String apiToken) {
        FilterRegistrationBean<AdminAuthFilter> registration =
                new FilterRegistrationBean<>(new AdminAuthFilter(apiToken));
        registration.addUrlPatterns("/api/admin/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
