package com.example.app.city;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * city 包装配集中点（change: add-city-module）：实现类不带 stereotype，
 * 端口实现全部经 {@code @Bean} 显式注册，包内一眼可辨"谁被装配"（惯例同 {@code RankingConfig}）。
 *
 * <p><b>{@link ObjectMapper} 取容器里既有那颗，本类不新建。</b>它在这里的职责只有一个——
 * 给 {@link JdbcCityRepository} 解码三个 {@code *_json} 列。新建第二颗会带进第二份配置
 * （命名策略、时间格式、特性开关），日后任一处改动都让"库里存的 JSON 到底是哪套规则产出的"
 * 无从判断；而 {@code @JsonNaming} 是逐类生效的注解，容器那颗的配置与本域的键名转换互不干扰，
 * 所以复用没有代价（{@code PostConfig:27-33} 同一口径）。
 *
 * <p><b>本类不注册 {@code Clock}。</b>城市域是纯读侧：两个时间戳都来自库行，
 * 没有任何一个值需要"现在几点"。写侧变更（管理端 CRUD）才需要注入时钟，
 * 那时按 {@code PostConfig} 的在册做法复用 {@code RankingConfig#rankingClock} 那颗，
 * MUST NOT 在这里补第二颗同类型 bean（那会让所有注入 {@code Clock} 的地方变成歧义装配）。
 */
@Configuration
public class CityConfig {

    @Bean
    CityRepository cityRepository(JdbcTemplate jdbc, ObjectMapper json) {
        return new JdbcCityRepository(jdbc, json);
    }

    @Bean
    CityService cityService(CityRepository cityRepository) {
        return new CityService(cityRepository);
    }
}
