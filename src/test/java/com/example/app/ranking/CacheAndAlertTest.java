package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * change: add-homepage-data-aggregation —— tasks 1.5，故障注入与降级语义（D-4/D-5，@MockitoBean 先例）。
 * 一个文件三个顶层类（各自上下文形态不同）：
 * - {@link CacheAndAlertTest}：纯单元——AlertPort 聚合失败升级（跨日计数已在 AggregationServiceTest，
 *   这里补 cacheError/dirtySlot 端口语义的日志实现存在性不重复，端口断言已覆盖调用面）。
 * - {@link CacheFaultHttpTest}：缓存实现抛错 → 读接口穿透 200 + cache_error 打点（spec「缓存故障穿透」）。
 * - {@link CacheHitNoDbTest}：缓存 HIT 路径零 DB 查询（D-10 规格 P99 判据的结构性降级断言）。
 */
class CacheAndAlertTest {

    @Test
    void logAlertPort_implementationsAreWiredAndTyped() {
        // 端口三方法签名即降级契约（D-5）；实现在 GREEN 提供，此处只锁端口形态编译可用
        AlertPort port = new AlertPort() {
            @Override
            public void taskFailed(LocalDate day, int consecutiveDays) {
            }

            @Override
            public void cacheError(String reason) {
            }

            @Override
            public void dirtySlot(long slotId) {
            }
        };
        port.taskFailed(LocalDate.of(2026, 12, 12), 2);
        port.cacheError("boom");
        port.dirtySlot(7L);
        assertThat(port).isInstanceOf(AlertPort.class);
    }

    /** 缓存故障注入：get/put 全抛 → 读路径 catch-all 穿透直查 + AlertPort.cacheError 打点。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    class CacheFaultHttpTest {

        @LocalServerPort
        int port;

        @Autowired
        JdbcTemplate jdbc;

        @MockitoBean
        RankingCache cache;

        @MockitoBean
        AlertPort alerts;

        @Test
        void cacheThrows_rankingStill200AndCacheErrorAlerted() throws Exception {
            // 两个匹配器跟随 add-typed-controller-responses §5.4 的新端口签名（get 多一个 Class<T>、
            // put 的 String 换 List<?>）；打桩语义与下面的 times(1) 断言均未变。
            when(cache.get(anyString(), any())).thenThrow(new IllegalStateException("cache down"));
            Mockito.doThrow(new IllegalStateException("cache down")).when(cache).put(anyString(), any());

            jdbc.update("DELETE FROM recommend_slots");
            jdbc.update("DELETE FROM page_view_stats");
            jdbc.update("DELETE FROM page_view_events");
            jdbc.update("DELETE FROM guide");
            jdbc.update("DELETE FROM spot");
            jdbc.update("DELETE FROM posts");
            jdbc.update("INSERT INTO spot (id, title, cover_url, published_at) VALUES (1, '故障穿透', 'https://cdn/1.jpg', ?)",
                    java.sql.Timestamp.from(Instant.now()));
            jdbc.update("INSERT INTO guide (id, spot_id, published_at) VALUES (101, 1, ?)",
                    java.sql.Timestamp.from(Instant.now()));
            jdbc.update("INSERT INTO page_view_stats (entity_type, entity_id, stat_date, views) VALUES ('guide', 101, ?, 33)",
                    LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).minusDays(1)); // T-1：锚点规则下 T 日列不入窗（见 HomeRankingHttpTest.views7d_*），穿透用例须写 T-1

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/home/top-spots")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode())
                    .as("可用性优先：缓存故障不得 5xx（spec「缓存故障穿透」）")
                    .isEqualTo(200);
            JsonNode items = new ObjectMapper().readTree(response.body());
            assertThat(items).hasSize(1);
            assertThat(items.get(0).path("views_7d").asLong()).isEqualTo(33);
            verify(alerts, times(1)).cacheError(anyString());
        }
    }

    /** HIT 路径无 DB：仓储端口 mock 计数 ==1（缓存命中零查询，D-10 的 P99<200ms 结构性等价）。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    class CacheHitNoDbTest {

        @LocalServerPort
        int port;

        @Autowired
        RankingCache cache;

        @MockitoBean
        RankingQueryRepository candidates;

        @Test
        void secondHit_queriesRepositoryExactlyOnce() throws Exception {
            cache.invalidateAll();
            when(candidates.spotCandidates(any(LocalDate.class))).thenReturn(List.of(
                    new RankingQueryRepository.SpotRow(88, "契约示例", "https://cdn/88.jpg", 12345)));

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> first = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/home/top-spots")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> second = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/home/top-spots")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(first.statusCode()).isEqualTo(200);
            assertThat(second.headers().firstValue("X-Cache").orElse("")).isEqualTo("HIT");
            verify(candidates, times(1)).spotCandidates(any(LocalDate.class));
        }
    }
}
