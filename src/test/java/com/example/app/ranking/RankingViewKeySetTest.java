package com.example.app.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * add-typed-controller-responses §5.1／§6.1 —— ranking 三个顶层视图加一个内嵌对象的<b>恰键集</b>锁
 * （design D-7 硬前置 ①）。
 *
 * <p><b>它是这一族静默失效的唯一报警器</b>。design D-7 记录本仓已经发生过<b>两次</b>同形事故：
 * {@code @JsonNaming} 挂在嵌套 record 的外壳类上对一个都不起作用（键集静默退回 camelCase，
 * {@code AuthDtos.java:22-27}）；注解从 {@code com.fasterxml} 那半包导入（Jackson 3 的 databind 半包是
 * {@code tools.jackson}）则编译过、启动过、转换一声不响不生效（{@code AuthDtos.java:28-33}）。两次的
 * 共同点是<b>编译器与既有测试都不报警</b>。ranking 比 auth 更险：它有 {@code views_7d} 这种带数字与
 * 下划线的键，任何"靠命名策略推导"的做法都在赌第三方对数字边界的处理，所以本域走逐字段
 * {@code @JsonProperty}（D-7）。逐字段注解要生效只有一种证明方式——把序列化出来的键集合与契约文件的
 * {@code properties} 逐项比对。这就是本类存在的理由。
 *
 * <p><b>出处是契约文件，不是测试里的手抄清单</b>（tasks 5.1 原文）。{@code contracts/home-ranking.openapi.yaml}
 * 是这两条端点的唯一权威（{@code OpenApiContractTest} 用 SHA-256 把它钉成锁），本类当场用 snakeyaml
 * 解析它（严格说是解析它的 {@code components.schemas} 块——契约整份此刻进不了任何 YAML 解析器，
 * 这个在册缺陷的来龙去脉与「为什么不能修它」见 {@link #schemas()}），因此：往视图加一个契约没有的键 → 红；
 * 删一个契约 {@code required} 里的键 → 红；改契约 →
 * 本类与 {@code OpenApiContractTest} 一起红，逼两边对齐。本类不出现任何硬编码的<b>字段名清单</b>，
 * 只出现两类不可避免的具名：登记项 {@link #TOP_SPOT_CONTRACT_ONLY_KEYS}（一处已知且契约自己承认
 * 未交付的缺口，不是清单，理由见它），以及 {@code author}／{@code nickname} 这一对<b>定位用</b>的名字
 * ——契约里 {@code author} 是就地内联对象、没有独立 schema 名，只能按名往下取，取到的键集仍来自契约。
 * §6.1 给管理端视图另接了<b>第二个出处</b>（建表脚本的列序，见
 * {@link #recommendSlotViewCarriesTheContractKeysInTableColumnOrder()}）：它同样是当场读文件取出来的，
 * 不是把键名再抄一遍，所以仍然落在"不出现硬编码清单"这条约束里面。
 *
 * <p><b>判据为什么不是原文的"完全相等"</b>（按实测收窄，tasks 5.1 勾选行登记偏离）：
 * {@code TopSpotItem} 的契约 {@code properties} 含六键，其中 {@code title_en} 的 description 逐字写着
 * 「后端尚未交付：缺席时前端回退 {@code title}，MUST NOT 因此判非法或丢弃条目」。所以
 * 「线上键集 ≡ 契约 properties」此刻<b>不可能</b>成立，照写会让本类在 §5.2 完成后仍红着一条与本变更
 * 无关的债。改成三条同样严格、方向正确的断言：契约 {@code required} 必须全部出现（缺一个即违约）；
 * 线上新键必须是 {@code properties} 的子集（多一个即私扩契约）；"契约有、实现无"那一组<b>逐名钉死</b>
 * ——而不是放开成"允许少一些"，因为一般化的"允许缺失"等于让任何键都能自称预留键。
 *
 * <p><b>视图类按<b>类名反射</b>加载而非 {@code import}</b>，这是刻意的。§5.1 按 TDD 要在视图存在之前就红，
 * 而本类的判据必须拿到视图类才能构造实例：直接 {@code import} 会让整个 test 源集编译中断、同一次运行里
 * 其余用例一起红，"红在这一条待实现的判据"就指认不出来；按名加载把红灯精确落在本类这三条用例上，且
 * §5.2 落地后<b>不需要改动本类任何一行</b>（不先把断言注释掉再"恢复"——{@code harness/guardrails.md:9}
 * 禁的正是这个动作）。代价是视图改名不会让本类编译失败，但 {@link #loadView} 的报文明确指出该改哪里。
 * 刻意不用 {@code assumeTrue} 跳过：跳过的用例是绿灯的假象，本变更要的是可贴进勾选行的红灯。
 *
 * <p><b>探针值不含业务语义</b>：组件一律填 {@code "probe"}／{@code 1}，只用来把键顶出来；值的正确性归
 * {@link RankingWireGoldenTest}（逐字节）与各 HTTP 用例。<b>两条读接口刻意不断键序</b>——record 的组件
 * 声明序会被 Jackson 当作序列化序，若在这里按契约声明序断言，会逼着实现去对齐一份<b>错的</b>顺序（实现里
 * {@code rank}／{@code source} 排在中间，而契约把 {@code RankedFields} 放在 {@code allOf} 第一位），
 * 而本变更的前提是 wire 零漂移；那里键序的权威锁是 {@link RankingWireGoldenTest} 的逐字节快照。
 * <b>管理端 {@code RecommendSlotView} 则断序</b>（§6.1），因为它有一个<b>与 wire 相等</b>的独立出处
 * ——表列序，见那条用例的方法注；"只在出处与 wire 相等的地方断序"是本类对断言可执行性的统一口径。
 */
class RankingViewKeySetTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 视图外壳类。按名引用，理由见类注。 */
    private static final String VIEW_ROOT = "com.example.app.ranking.RankingViews";

    @Test
    void topSpotItemCarriesExactlyTheDeliveredContractKeys() {
        Set<String> properties = contractProperties("TopSpotItem");
        List<String> delivered = deserializedKeysOf(loadView(VIEW_ROOT + "$TopSpotItem"));

        // 三条合起来在集合上把线上键集完全钉成「契约 properties 减去 title_en」，故不必再手抄一遍期望键。
        assertThat(delivered)
                .as("契约 required 缺任何一(个)都是违约")
                .containsAll(contractRequired("TopSpotItem"));
        assertThat(delivered)
                .as("线上新增契约 properties 之外的键＝私扩契约，须先改契约再改视图")
                .isSubsetOf(properties);
        assertThat(missingFrom(properties, delivered))
                .as("「契约有、实现无」须逐名钉死；将来交付 title_en 时这条会红，须同步前端镜像")
                .containsExactlyInAnyOrderElementsOf(TOP_SPOT_CONTRACT_ONLY_KEYS);
    }

    @Test
    void hotPostItemCarriesExactlyTheContractKeysIncludingPlaceholders() {
        Set<String> properties = contractProperties("HotPostItem");
        List<String> delivered = deserializedKeysOf(loadView(VIEW_ROOT + "$HotPostItem"));

        assertThat(delivered)
                .as("HotPostItem 线上键集须与契约 properties 同集（含 D-7 占位键 post_type/tags/author）")
                .containsExactlyInAnyOrderElementsOf(properties);
        assertThat(delivered)
                .as("契约 required 缺任何一(个)都是违约")
                .containsAll(contractRequired("HotPostItem"));
        assertThat(missingFrom(properties, delivered))
                .as("hot-posts 的 properties 与 required 同集，实现不该有任何缺席键")
                .isEmpty();
    }

    /**
     * {@code author} 单列一条：它是契约里唯一的<b>内嵌对象</b>，也是 {@code nickname} 那个
     * 「作者域接管前恒 null」占位的载体。只断 {@code HotPostItem} 顶层键集看不见它的内部形状——
     * 把 {@code nickname} 从内嵌对象里删掉、或让 {@code @JsonInclude(NON_NULL)} 把这个 null 值抹掉，
     * 顶层断言都照样全绿。§1.4 登记过 {@code path("nickname")} 在全仓零命中，这一层正是那个缺口。
     */
    @Test
    void hotPostAuthorInnerObjectCarriesTheNullableNicknameKeyEvenWhenNull() {
        String json = MAPPER.writeValueAsString(instantiate(loadView(VIEW_ROOT + "$HotPostItem")));
        JsonNode author = MAPPER.readTree(json).path("author");

        assertThat(author.has("nickname"))
                .as("author.nickname 是契约里唯一的内嵌可空键，探针值是字符串所以此处只证明它存在；"
                        + "值为 null 时仍写出由 RankingWireGoldenTest 的逐字节快照锁")
                .isTrue();
        assertThat(new ArrayList<>(author.propertyNames()))
                .as("author 的键集须等于契约内联 properties（多一个键即私扩契约）")
                .containsExactlyInAnyOrderElementsOf(nestedProperties("HotPostItem", "author"));
    }

    /**
     * §6.1 —— 管理端视图 {@code RecommendSlotView} 的<b>恰键集与键序</b>锁。两个出处各管一段，谁也不覆盖谁：
     * <b>键集合</b>来自契约 {@code RecommendSlotView}（{@code allOf} 合并 {@code RecommendSlotInput} 八键
     * ＋ {@code id}/{@code updated_at}）；<b>键序</b>来自 {@code db/migration/V1__homepage_aggregation.sql}
     * 的 {@code recommend_slots} <b>列序</b>，出处是 {@code openspec/specs/homepage-data-aggregation/spec.md:68}
     * 那句「字段即表列（不含 {@code id}/{@code updated_at}），出参含」。
     *
     * <p><b>为什么这一条断键序、上面两条读接口不断</b>：管理端表列序<b>恰好</b>等于今天的 wire 序
     * （{@code id} 在首位，{@link RankingWireGoldenTest} 的 {@code Admin} 部分逐字节锁着），所以按列序断言
     * 既给得出出处又不要求改 wire；而 {@code TopSpotItem}／{@code HotPostItem} 的契约声明序与 wire <b>不等</b>
     * （契约把 {@code RankedFields} 放 {@code allOf} 首位，wire 里 {@code rank}/{@code source} 在末尾与
     * {@code reply_count} 之后），照契约断就会逼实现改 wire——那违反本变更的零漂移前提，所以那里只能不断序。
     * 顺带说清：本 schema 的契约 {@code allOf} 合并序把 {@code id} 排在 {@code enabled} 之后，同样与 wire 不等，
     * 所以取列序而不是取契约序，理由与读接口那两条是同一条。
     *
     * <p>附带把 spec「字段即表列」这句话变成机器判据：契约 {@code properties} 与表列必须<b>同集</b>。将来
     * 加列不改契约、或契约加字段不建列，都会在这里红，而不是等前端读到 {@code undefined} 才发现。
     */
    @Test
    void recommendSlotViewCarriesTheContractKeysInTableColumnOrder() {
        Set<String> properties = contractProperties("RecommendSlotView");
        List<String> columns = tableColumnOrder();
        List<String> delivered = deserializedKeysOf(loadView(VIEW_ROOT + "$RecommendSlotView"));

        assertThat(properties)
                .as("「字段即表列」（spec.md:68）：契约 properties 与 recommend_slots 列必须同集")
                .containsExactlyInAnyOrderElementsOf(columns);
        assertThat(delivered)
                .as("契约 required（含 id/updated_at）缺任何一(个)都是违约")
                .containsAll(contractRequired("RecommendSlotView"));
        assertThat(delivered)
                .as("管理端线上键集须与契约 properties 同集；此处不留未交付的预留键登记位")
                .containsExactlyInAnyOrderElementsOf(properties);
        assertThat(delivered)
                .as("键序须等于表列序（id 在首位），不是契约 allOf 的合并序")
                .containsExactlyElementsOf(columns);
    }

    // ---------- 辅助方法：表列序侧（§6.1 键序的出处） ----------

    /** 建表脚本在类路径上的位置（{@code src/main/resources} 由 resources 插件复制，test 类路径可见）。 */
    private static final String MIGRATION = "db/migration/V1__homepage_aggregation.sql";
    private static final String TABLE = "recommend_slots";

    /**
     * 从迁移脚本读 {@code recommend_slots} 的列序。列名取每行第一个标识符、剥掉行内 {@code --} 注释；
     * 块边界按 {@code CREATE TABLE recommend_slots (} 到其后首个行首 {@code )} 取。
     *
     * <p>每一步取不到预期形状都<b>显式抛错</b>而不是回退成一份写死的列名清单：这条判据的全部价值在于
     * "顺序的出处是 DDL"，一旦允许回退就等于手抄清单换个写法，而手抄清单正是本类类注禁止的东西。
     */
    private static List<String> tableColumnOrder() {
        String sql;
        try (InputStream in = RankingViewKeySetTest.class.getClassLoader().getResourceAsStream(MIGRATION)) {
            if (in == null) {
                throw new IllegalStateException("类路径上找不到迁移脚本 " + MIGRATION + "，读不到 "
                        + TABLE + " 的列序");
            }
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("读迁移脚本失败：" + MIGRATION, e);
        }
        String marker = "CREATE TABLE " + TABLE + " (";
        int from = sql.indexOf(marker);
        if (from < 0) {
            throw new IllegalStateException(MIGRATION + " 里找不到 \"" + marker + "\"，键序的出处失效");
        }
        int body = from + marker.length();
        int end = sql.indexOf("\n)", body);
        if (end < 0) {
            throw new IllegalStateException(TABLE + " 的建表块没有闭合的行首 \")\"，键序的出处失效");
        }
        List<String> columns = new ArrayList<>();
        for (String line : sql.substring(body, end).split("\n")) {
            String stripped = line.replaceFirst("--.*$", "").trim();
            if (!stripped.isEmpty()) {
                columns.add(stripped.split("\\s+")[0]);
            }
        }
        if (columns.size() < 2) {
            throw new IllegalStateException(TABLE + " 的列解析出来只有 " + columns + "，DDL 形状可能改了");
        }
        return List.copyOf(columns);
    }

    // ---------- 辅助方法：契约侧 ----------

    /**
     * 「契约有、实现无」的<b>具名</b>登记，不是手抄清单：{@code title_en} 是
     * {@code unify-spot-display-name-en} 预留的可选可空键，契约里它的 description 逐字写着
     * 「后端尚未交付：缺席时前端回退 title，MUST NOT 因此判非法或丢弃条目」，所以此刻缺席是<b>正确状态</b>，
     * 不是本变更要结的债。
     *
     * <p>为什么不把判据写成"允许缺一些"：一般化的"允许缺失"等于给实现里任何一个漏键发空白支票——少一个键
     * 反而合规，恰键集锁当场失效。具名登记的代价是将来后端真交付 {@code title_en} 时本条判红，那是设计好的
     * 提醒，届时须连同前端镜像 {@code content/top-spots.ts} 一起改。
     */
    private static final Set<String> TOP_SPOT_CONTRACT_ONLY_KEYS = Set.of("title_en");

    private static Set<String> contractProperties(String schemaName) {
        return new LinkedHashSet<>(childMap(contract(schemaName), "properties", schemaName).keySet());
    }

    private static List<String> contractRequired(String schemaName) {
        return childList(contract(schemaName), "required", schemaName).stream().map(String.class::cast).toList();
    }

    /**
     * 取内嵌对象的键集。契约里 {@code author} 是<b>就地内联</b>对象（没有独立 schema 名），只能从宿主的
     * {@code properties} 往下取；这也正是它容易被漏测的原因——顶层断言看不见它。
     */
    private static Set<String> nestedProperties(String hostSchema, String property) {
        Map<String, Object> nested = childMap(childMap(contract(hostSchema), "properties", hostSchema),
                property, hostSchema + " 的 " + property);
        return new LinkedHashSet<>(childMap(nested, "properties", hostSchema + "." + property).keySet());
    }

    /**
     * 取 schema 并把 {@code allOf} 各片段合并成一份 {@code properties} ＋ {@code required}。
     * 两条读接口都写成 {@code allOf: [$ref RankedFields, 本地对象]}，不合并就少 {@code rank}／{@code source}
     * 两个必查键；直接读顶层 {@code properties} 则对这种形状只能取到空。
     */
    private static Map<String, Object> contract(String schemaName) {
        Map<String, Object> declared = childMap(schemas(), schemaName, "components.schemas");
        List<Object> pieces = declared.containsKey("allOf")
                ? childList(declared, "allOf", schemaName)
                : List.of(declared);
        Map<String, Object> properties = new LinkedHashMap<>();
        List<Object> required = new ArrayList<>();
        for (Object piece : pieces) {
            Map<String, Object> fragment = fragmentSchema(piece, schemaName);
            properties.putAll(mapOrEmpty(fragment.get("properties"), schemaName + " 的片段 properties"));
            required.addAll(listOrEmpty(fragment.get("required"), schemaName + " 的片段 required"));
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        merged.put("properties", properties);
        merged.put("required", required);
        return merged;
    }

    /** 一个 {@code allOf} 片段：带 {@code $ref} 就解引用，否则片段本身就是 schema。 */
    private static Map<String, Object> fragmentSchema(Object piece, String schemaName) {
        Map<String, Object> fragment = map(piece, schemaName + " 的 allOf 片段");
        if (!fragment.containsKey("$ref")) {
            return fragment;
        }
        if (!(fragment.get("$ref") instanceof String ref)) {
            throw new IllegalStateException(schemaName + " 的 allOf 片段里 $ref 不是字符串，实得 "
                    + describe(fragment.get("$ref")));
        }
        return resolveRef(ref);
    }

    /** 只认本契约内部的 {@code #/components/schemas/Name}；其它引用形式显式失败，不静默少并键。 */
    private static Map<String, Object> resolveRef(String ref) {
        String prefix = "#/components/schemas/";
        if (!ref.startsWith(prefix) || ref.length() == prefix.length()) {
            throw new IllegalStateException("本类只解析 " + prefix + "Name 形式的引用，契约里实得 " + ref);
        }
        return childMap(schemas(), ref.substring(prefix.length()), "经 " + ref + " 引用的");
    }

    /**
     * 取契约的 {@code components.schemas} 映射（本类取键的唯一权威）。定位逻辑复用同包的
     * {@code OpenApiContractTest#locateContractsFile()}（包级私有 static，该文件未被编辑），不抄第二份
     * 「向上探测 6 级」。
     *
     * <p><b>为什么解析的是块而不是整份文件</b>：契约此刻<b>整份读不进任何 YAML 解析器</b>——
     * {@code contracts/home-ranking.openapi.yaml:210} 写着 {@code detail: recommend slot not found: 42}，
     * 未加引号的 plain scalar 里带 {@code ": "} 是 YAML 语法错误，snakeyaml 在
     * {@code mapping values are not allowed here, line 210} 直接抛 {@code ScannerException}。
     * 这个缺陷从没被人看见是因为<b>没有任何消费方真的解析过它</b>：后端的
     * {@code OpenApiContractTest:43} 只做 {@code yaml.contains(...)} 字符串断言（§1.4 已登记它对结构无感），
     * 前端的 {@code top-spots-contract.test.ts:13-42} 同样是逐行缩进切片。tasks 5.1 要求「用 snakeyaml 解析」，
     * 而<b>改契约的字节不在本变更范围</b>：它同时被后端 {@code LOCKED_SHA256} 与前端
     * {@code notice-normalize.test.ts:202} 两处 SHA 锁钉住、本变更 §8.1 又要求 sha 与基线逐字符一致，
     * 且 {@code add-openapi-integration/proposal.md:61} 已把「修改这两份契约的字节」明确列为该变更 Out of
     * Scope（避免与其它在途变更踩同一文件）。所以按「块边界锚点 + 真解析」落地：锚点行必须唯一存在，
     * 块尾以缩进回落到 2 及以内为准，二者任一不成立即显式抛错。<b>切片本身不改动契约语义，也不阻止
     * 将来契约被修好后这段代码照样工作</b>。缺陷本身已登记待 §9.1 落 backlog。
     *
     * <p>每次调用重读文件，不缓存：一次运行总共解析几次，不值得为此换成静态字段——静态初始化一旦失败在
     * JUnit 里会以 {@code ExceptionInInitializerError} / {@code NoClassDefFoundError} 面目出现，把「契约块
     * 读不到」伪装成「测试类初始化失败」，三条用例一起报错却指认不出红灯落在哪一步（实测踩过，见 tasks
     * §5.1 证据）。
     */
    private static Map<String, Object> schemas() {
        String path = OpenApiContractTest.locateContractsFile().toString();
        List<String> lines;
        try {
            lines = Files.readString(OpenApiContractTest.locateContractsFile()).lines().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("读不到契约文件 " + path, e);
        }
        int from = anchor(lines, path);
        List<String> block = lines.subList(from + 1, blockEnd(lines, from));
        Map<String, Object> parsed = map(new Yaml().load(String.join("\n", block)), "components.schemas");
        if (parsed.isEmpty()) {
            throw new IllegalStateException("契约的 components.schemas 块解析出来是空的（" + path + "）");
        }
        return parsed;
    }

    /** {@code components} 下 {@code schemas} 的唯一锚点行。出现两次就无法判定块边界。 */
    private static final String SCHEMAS_ANCHOR = "  schemas:";

    private static int anchor(List<String> lines, String path) {
        int found = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).equals(SCHEMAS_ANCHOR)) {
                continue;
            }
            if (found >= 0) {
                throw new IllegalStateException("契约里有两处 \"" + SCHEMAS_ANCHOR + "\" 锚点行，无法确定 "
                        + "components.schemas 块的边界（" + path + "）");
            }
            found = i;
        }
        if (found < 0) {
            throw new IllegalStateException("契约里找不到锚点行 \"" + SCHEMAS_ANCHOR + "\"，schema 区的形状"
                    + "可能改了（" + path + "）");
        }
        return found;
    }

    /** 块尾＝第一行非空且缩进回落到 2 及以内（那已是 {@code components} 的兄弟节点）。 */
    private static int blockEnd(List<String> lines, int from) {
        for (int i = from + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || line.startsWith("   ") || line.trim().startsWith("#")) {
                continue;
            }
            return i;
        }
        return lines.size();
    }

    private static Map<String, Object> childMap(Map<String, Object> parent, String key, String where) {
        return map(parent.get(key), where + "." + key);
    }

    private static List<Object> childList(Map<String, Object> parent, String key, String where) {
        return list(parent.get(key), where + "." + key);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value, String where) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalStateException("契约在 " + where + " 处不是映射，实得" + describe(value));
        }
        return (Map<String, Object>) raw;
    }

    private static Map<String, Object> mapOrEmpty(Object value, String where) {
        return value == null ? Map.of() : map(value, where);
    }

    private static List<Object> list(Object value, String where) {
        if (!(value instanceof List<?> raw)) {
            throw new IllegalStateException("契约在 " + where + " 处不是列表，实得" + describe(value));
        }
        return List.copyOf(raw);
    }

    private static List<Object> listOrEmpty(Object value, String where) {
        return value == null ? List.of() : list(value, where);
    }

    /** 报文必须分得清「键不存在」和「值为 null」——两者的修法完全不同。 */
    private static String describe(Object value) {
        return value == null ? "缺失或为 null" : "一个 " + value.getClass().getSimpleName();
    }

    // ---------- 辅助方法：视图侧 ----------

    /**
     * 线上键集＝探针实例序列化后再解析出来的键。必须走"真的序列化一次"这一步：读 Java 组件名或
     * {@code @JsonProperty} 注解值都只能证明源码写了什么，证明不了 Jackson 3 那半包名陷阱有没有生效。
     */
    private static List<String> deserializedKeysOf(Class<?> view) {
        return new ArrayList<>(MAPPER.readTree(MAPPER.writeValueAsString(instantiate(view))).propertyNames());
    }

    /**
     * 「契约有、实现无」那一组差集。用 {@link LinkedHashSet} 保序，让红灯报文按契约声明序列出漏键。
     */
    private static Set<String> missingFrom(Set<String> contractKeys, Collection<String> delivered) {
        Set<String> missing = new LinkedHashSet<>(contractKeys);
        missing.removeAll(delivered);
        return missing;
    }

    private static Class<?> loadView(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            return fail("视图类尚不存在：" + name + "（§5.1／§6.1 的 RED）。请在 backend/src/main/java/com/example/app"
                    + "/ranking/RankingViews.java 里补上这个嵌套 record，字段拼写用逐字段 @JsonProperty（design D-7）");
        }
    }

    /**
     * 用探针值走规范构造器造实例。刻意要求组件表与规范构造器逐项对齐：不等说明这个 record 的形状不是
     * 「组件即字段」，那时按组件构造会失败或静默少键，本类的恰键集判据也就不再成立，所以显式抛错而不是绕路。
     */
    private static Object instantiate(Class<?> type) {
        if (!type.isRecord()) {
            throw new IllegalStateException(type.getName() + " 不是 record，无法按组件构造探针实例");
        }
        RecordComponent[] components = type.getRecordComponents();
        Class<?>[] parameterTypes = new Class<?>[components.length];
        Object[] arguments = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            parameterTypes[i] = components[i].getType();
            arguments[i] = probeValue(components[i]);
        }
        try {
            return type.getDeclaredConstructor(parameterTypes).newInstance(arguments);
        } catch (ReflectiveOperationException | IllegalArgumentException e) {
            throw new IllegalStateException("构造探针实例失败：" + type.getName() + " 的规范构造器与组件表 "
                    + componentNames(components) + " 不匹配或不可见", e);
        }
    }

    private static List<String> componentNames(RecordComponent[] components) {
        List<String> names = new ArrayList<>();
        for (RecordComponent component : components) {
            names.add(component.getType().getSimpleName() + " " + component.getName());
        }
        return names;
    }

    /**
     * 探针值只为把键顶出来，不含业务语义（值的正确性归 {@link RankingWireGoldenTest} 的逐字节快照）。
     * 新组件类型必须先在这里登记探针值——漏登记会显式抛错，不会悄悄给出一个 {@code null} 让
     * {@code @JsonInclude} 把键抹掉、从而让恰键集断言假绿。
     */
    private static Object probeValue(RecordComponent component) {
        Class<?> type = component.getType();
        if (type == String.class) {
            return "probe";
        }
        if (type == int.class || type == Integer.class) {
            return 1;
        }
        if (type == long.class || type == Long.class) {
            return 1L;
        }
        if (type == boolean.class || type == Boolean.class) {
            return false;
        }
        if (type == List.class) {
            return List.of("probe");
        }
        if (type.isRecord()) {
            return instantiate(type);
        }
        throw new IllegalStateException("没有为 " + component.getDeclaringRecord().getName() + "#" + component.getName()
                + "（类型 " + type.getName() + "）登记探针值；见 probeValue 的说明");
    }
}
