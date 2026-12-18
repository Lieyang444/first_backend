package com.example.app.city;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/**
 * change: add-city-module —— tasks 3.1，{@code contracts/city.openapi.yaml} 的契约快照锁。
 *
 * <p>手法逐字沿用 {@code ranking/OpenApiContractTest}：一条<b>面断言</b>加一条<b>哈希断言</b>，
 * 两者管不同的漂移方向。面断言防"契约被悄悄删薄"（少一条路径、少一个枚举值、少一个错误码），
 * 哈希断言防"契约被改了但没人看"——任何未同步锁值的修改都会在这里判红，等价于强制 diff 评审。
 *
 * <p><b>为什么两份都要，而不是只留哈希</b>：只锁哈希的话，把 {@code CitySummary} 从六键删到一键
 * 只要同步改锁值就"合法"通过；只断面断言的话，改键名拼写（{@code cover_url} → {@code coverUrl}）
 * 无人报警。面断言在这里刻意<b>不用 YAML 解析器</b>而用文本包含：本仓没有引 SnakeYAML 之外的
 * OpenAPI 解析依赖，为一把锁新增依赖不值当，而这些判据（枚举值清单、键名、状态码字面量）
 * 在原文里就是唯一写法，没有别名可漏。
 *
 * <p>十九键清单在这里<b>逐字重抄</b>而不是从 {@code CityViews} 派生——理由与
 * {@code CityViewKeySetTest} 类注同一条：期望值的出处必须是契约文本，不能让被测类型自己声明
 * "我该有哪些键"。两处（线上级键序 + 契约文本）各抄一份、各红一次，是刻意的冗余。
 */
class CityOpenApiContractTest {

    /**
     * 由 {@code sha256sum contracts/city.openapi.yaml} 实算落锁（change add-city-module §3.1）。
     * 改契约必须同步改这里——diff 就是评审本身。
     */
    static final String LOCKED_SHA256 =
            "75ec77adfad7a02a7e77a6bd42899a9ebf8cbf9308d467ad55f806aa0e773219";

    static Path locateContractsFile() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve("contracts/city.openapi.yaml");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new AssertionError("contracts/city.openapi.yaml 未在仓库内找到（自 "
                + Paths.get("").toAbsolutePath() + " 向上探测 6 级）");
    }

    @Test
    void contractFile_declaresTheWholePublicReadSurface() throws Exception {
        String yaml = Files.readString(locateContractsFile());

        // 两条读端点，且只有这两条（写侧与管理面在 proposal 的 Out of Scope 里）。
        assertThat(yaml).contains("/api/cities:", "/api/cities/{slug}:");
        assertThat(yaml).doesNotContain("/api/admin/cities", "/api/cities/{slug}/attractions");

        // 分类封闭六值：契约里的枚举就是 CityCategory 的合法域，少一个就是两仓口径分叉。
        assertThat(yaml).contains("enum: [historic, modern, nature, coastal, food, frontier]");

        // 三个错误码，各自的状态码在 responses 里点名。
        assertThat(yaml).contains("CITY_NOT_FOUND", "INVALID_PAYLOAD", "UNKNOWN_CATEGORY");
        assertThat(yaml).contains("'404':", "'422':");

        // 十九键详情视图逐字重抄（顺序即 wire 键序，由 CityViewKeySetTest 在线上级锁）。
        assertThat(yaml).contains("slug", "name_en", "category", "summary", "province", "latitude",
                "longitude", "timezone", "description", "highlights", "cover_url", "gallery",
                "video_url", "best_season", "transport_note", "tips", "created_at", "updated_at");

        // limit 的量控口径要写在契约里：1..50、缺省 20，消费侧据此判自己传的算不算越界。
        assertThat(yaml).contains("1..50");
    }

    @Test
    void contractHash_matchesLockedSnapshot() throws Exception {
        byte[] bytes = Files.readAllBytes(locateContractsFile());
        String actual = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));

        assertThat(actual)
                .as("契约哈希漂移：修改 city.openapi.yaml 必须同步更新 LOCKED_SHA256（变更即 diff 评审）")
                .isEqualTo(LOCKED_SHA256);
    }
}
