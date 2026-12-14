package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/**
 * change: add-homepage-data-aggregation —— tasks 1.6，OpenAPI 契约快照锁（D-3）。
 * 契约文件 `contracts/home-ranking.openapi.yaml` 是两读接口+管理 API 的唯一出处：
 * ① 存在且含两读、管理 CRUD、422/401 错误 schema、source 封闭枚举、X-Cache 头定义；
 * ② SHA-256 与库内锁定值一致——任何未同步锁值的修改在 CI 即失败（等价规格 §7「schema 快照进 CI」）。
 * 哈希占位 `PENDING-LOCK-IN-GREEN-2.7`：契约文件落地（GREEN 2.7）后计算替换，
 * 之后文件改动必须同步锁值（= diff 评审的机器形态）。
 */
class OpenApiContractTest {

    /** GREEN 2.7 落地契约文件后由 `sha256sum contracts/home-ranking.openapi.yaml` 计算替换。 */
    // unify-spot-display-name-en：TopSpotItem 预留可选可空 title_en（后端尚未返回该字段），
    // 契约文本变了故锁值随之更新；后端主代码与本测试的语义断言均未改动。
    static final String LOCKED_SHA256 = "8015c9664e3b20d0883611da005e8ff33479a4bde2964fd34374dae7b09ece37";

    static Path locateContractsFile() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && dir != null; i++, dir = dir.getParent()) {
            Path candidate = dir.resolve("contracts/home-ranking.openapi.yaml");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new AssertionError("contracts/home-ranking.openapi.yaml 未在仓库内找到（自 "
                + Paths.get("").toAbsolutePath() + " 向上探测 6 级）");
    }

    @Test
    void contractFile_existsWithCompleteSurface() throws Exception {
        String yaml = Files.readString(locateContractsFile());

        // 两读接口 + 响应 shape
        assertThat(yaml).contains("/api/home/top-spots", "/api/home/hot-posts");
        assertThat(yaml).contains("rank", "spot_id", "cover_url", "views_7d", "post_id", "reply_count");
        assertThat(yaml).contains("X-Cache");
        // source 枚举封闭
        assertThat(yaml).contains("auto");
        assertThat(yaml).contains("editorial");
        // 管理 CRUD 全动词 + 401
        assertThat(yaml).contains("/api/admin/recommend-slots");
        assertThat(yaml).contains("put:", "patch:", "delete:");
        assertThat(yaml).contains("401");
        // 错误 schema：INVALID_LIMIT + 管理校验码
        assertThat(yaml).contains("INVALID_LIMIT", "INVALID_POSITION", "INVALID_TIME_WINDOW",
                "ITEM_NOT_FOUND", "INVALID_SLOT_KEY");
        assertThat(yaml).contains("422");
    }

    @Test
    void contractHash_matchesLockedSnapshot() throws Exception {
        byte[] bytes = Files.readAllBytes(locateContractsFile());
        String actual = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        assertThat(actual)
                .as("契约哈希漂移：修改 openapi.yaml 必须同步更新 LOCKED_SHA256（变更即 diff 评审）")
                .isEqualTo(LOCKED_SHA256);
    }
}
