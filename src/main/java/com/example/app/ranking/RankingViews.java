package com.example.app.ranking;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * add-typed-controller-responses §5.2／§6.2：ranking 两条读接口与四条管理端出参的对外形状。
 *
 * <p>在此之前这两条端点的载荷是 {@code String}——{@code RankingService} 手工往 {@code LinkedHashMap}
 * 里 {@code put} 再 {@code writeValueAsString}，控制器把那个串原样装进 {@code ResponseEntity}。于是
 * 键集合没有任何编译期产物保证：往 map 里多 {@code put} 一个键、少 {@code put} 一个键、把
 * {@code views_7d} 写成 {@code views7d}，全仓在改造前都没有一处会红（{@code harness/guardrails.md}
 * 的"静默失效"族）。本类把这份形状从运行期的字符串拼装搬进类型系统，守卫
 * {@code ResponseSurfaceArchitectureTest} 从此要求这两条端点的载荷是本类的具名视图。
 *
 * <p><b>为什么拼写用逐字段 {@code @JsonProperty} 而不是 {@code @JsonNaming(SnakeCaseStrategy)}</b>
 * （design D-7）：{@code views_7d} 这个键带数字与下划线的边界，用命名策略就等于把 {@code views7d} →
 * {@code views_7d} 这一跳押在第三方怎么切数字边界上；{@code rank} 与 {@code source} 由
 * {@code RankedFields} 共用、{@code spot_id} 按契约是<b>字符串</b>承载（前端 JS number 精度防御），
 * 这些都不是"策略能推出来"的东西。逐字段钉死之后，唯一的报警器是键集锁
 * （{@code RankingViewKeySetTest}，出处直接取契约文件），而不是靠人记住第三方策略的实现细节。
 *
 * <p><b>本仓 Jackson 的半包名陷阱，新增 JSON 注解时最容易搞错的一点</b>（原文转述自
 * {@code auth/AuthDtos.java:28-33}，那里已经为它付过一次代价）：<b>本仓的 Jackson 是 3.x，databind
 * 的包名是 {@code tools.jackson}。</b>注解若从 {@code com.fasterxml.jackson.databind.annotation}
 * 导入，编译照过、启动照过，但 Jackson 3 只认 {@code tools.jackson.databind.annotation.JsonNaming}，
 * 命名转换一声不响地不生效——症状与"注解挂在外壳类上对嵌套 record 不起作用"完全相同（键集退回
 * camelCase），而恰键集断言是这条唯一的报警器。<b>注解类本身（{@code @JsonIgnore} 那一族、也包括
 * 本类用的 {@code @JsonProperty}）仍住在 {@code com.fasterxml.jackson.annotation}，两半包名不一致</b>。
 * 本文件里这个 import 就是这条陷阱的落点：把它改成 {@code tools.jackson...} 那半包，编译直接失败
 * 算是运气好；真正危险的是反过来——把 {@code @JsonNaming} 从 {@code com.fasterxml} 那半包导入会<b>编译通过</b>。
 *
 * <p><b>组件声明序就是 wire 键序</b>：Jackson 序列化 record 走规范构造器的参数序，即这里的声明序。
 * 声明序照的是<b>改造前 {@code LinkedHashMap} 的插入序</b>，不是契约里的声明序——契约把
 * {@code RankedFields} 放在 {@code allOf} 第一位，看着像 {@code rank}/{@code source} 该排前面，
 * 但今天的 wire 里 {@code top-spots} 是 {@code rank}/{@code source} 排在末尾、{@code hot-posts}
 * 排在 {@code reply_count} 之后。本变更的前提是 wire 零漂移，所以这里<b>不得</b>"照契约顺手理顺顺序"；
 * 键序的权威锁是 {@code RankingWireGoldenTest} 的逐字节快照。
 *
 * <p>两条<b>榜视图</b>刻意不提供 {@code from(SpotRow)} 这类映射点（与 {@code task.TaskViews.from(Task)}
 * 不同）：task 的映射是纯字段改名，可以写成一对一全函数；这里的每一项还要额外带<b>榜位</b>
 * （{@code items.size() + 1}）、{@link RankingOverlay} 给的 {@code source}，以及 D-7 那组占位回退常量
 * （{@code post_type="discussion"}、{@code tags=[]}、{@code author.nickname=null}）。把它们塞进视图
 * 就等于让对外形状反过来依赖 {@link RankingQueryRepository} 的行形状，所以构造点留在
 * {@link RankingService}，本类只持有形状。{@link RecommendSlotView} 是这条例外的<b>反例</b>：
 * 它的映射确实是纯字段改名加三次 {@code toString()}，所以照 {@code TaskViews} 的形状给了
 * {@code from(RecommendSlot)}——"有没有映射点"取决于映射本身是不是全函数，不是取决于包里的统一风格。
 */
public final class RankingViews {

    private RankingViews() {
    }

    /**
     * 热门景点榜条目。{@code spotId} 是 {@link String} 而不是 {@code long}：契约写着「字符串承载
     * （前端 JS number 精度防御），值为雪花/自增 id 的十进制文本」，改成数字就是一次 wire 破坏。
     *
     * <p>契约的 {@code properties} 里有第七键 {@code title_en}（{@code unify-spot-display-name-en}
     * 预留、非 {@code required}，description 逐字写「后端尚未交付」）。本类<b>不</b>预先声明它：
     * 现在写出来会平白多一个恒为 {@code null} 的线上键，而契约要求缺席时前端回退 {@code title}。
     * 这一处"契约有、实现无"由 {@code RankingViewKeySetTest.TOP_SPOT_CONTRACT_ONLY_KEYS} 具名登记，
     * 将来交付它时那条断言会红，逼着连同前端镜像 {@code frontend/src/content/top-spots.ts} 一起改。
     */
    public record TopSpotItem(@JsonProperty("spot_id") String spotId,
                              @JsonProperty("title") String title,
                              @JsonProperty("cover_url") String coverUrl,
                              @JsonProperty("views_7d") long views7d,
                              @JsonProperty("rank") int rank,
                              @JsonProperty("source") String source) {
    }

    /**
     * 热帖榜条目。{@code author}／{@code postType}／{@code tags} 三个是 design D-7 的占位回退：
     * 作者域与内容域接管前给契约稳定的回退值，字段本身仍必出（契约把它们都列进 {@code required}）。
     *
     * <p>{@code lastReplyAt} 是 {@link String} 而不是 {@code Instant}（design D-3）：今天的 wire 就是
     * {@code publishedAt().toString()} 的结果，改用 {@code Instant} 等于把时刻格式（零秒要不要写出、
     * 时区后缀形态）交给 Jackson 时间模块的默认值去决定，而 §1.4 实测登记过 {@code last_reply_at}
     * 此前只被断言过 {@code contains("T")}，分不清 {@code 10:00Z} 与 {@code 10:00:00Z}。字符串把
     * 格式钉在调用点，格式本身由 {@code RankingWireGoldenTest} 逐字节锁。
     */
    public record HotPostItem(@JsonProperty("post_id") String postId,
                              @JsonProperty("title") String title,
                              @JsonProperty("reply_count") long replyCount,
                              @JsonProperty("rank") int rank,
                              @JsonProperty("source") String source,
                              @JsonProperty("author") HotPostAuthor author,
                              @JsonProperty("post_type") String postType,
                              @JsonProperty("tags") List<String> tags,
                              @JsonProperty("last_reply_at") String lastReplyAt) {
    }

    /**
     * 帖子作者。当前只有 {@code nickname} 一键，且恒为 {@code null}（D-7 占位列回退：作者域接管前
     * 无来源）。它在 wire 上必须<b>写出</b> {@code "author":{"nickname":null}}，不是省略——所以本类
     * 刻意不带 {@code @JsonInclude(NON_NULL)}：契约把 {@code author} 列进 {@code required}，
     * 客户端可以无条件读 {@code author.nickname}。§1.4 实测登记过全仓此前对
     * {@code path("nickname")} 零命中，这条锁现在在 {@code RankingWireGoldenTest} 与
     * {@code RankingViewKeySetTest} 两处。
     */
    public record HotPostAuthor(@JsonProperty("nickname") String nickname) {
    }

    /**
     * 推荐位管理端视图（§6.2）。十组件的<b>声明序就是表列序</b>——{@code V1__homepage_aggregation.sql}
     * 里 {@code recommend_slots} 的列序，恰好也等于改造前 {@code RecommendAdminService.viewMap()} 的
     * {@code LinkedHashMap} 插入序，所以按它声明既不动 wire、又有一个不是手抄的出处
     * （spec「字段即表列（不含 id/updated_at），出参含」）。注意契约自己的顺序<b>不是</b>这个：
     * {@code RecommendSlotView} 把 {@code id}/{@code updated_at} 放在 {@code allOf} 的第二个片段，
     * 合并出来 {@code id} 排在 {@code enabled} 之后——<b>不得</b>照它排，键序锁在
     * {@code RankingViewKeySetTest.recommendSlotViewCarriesTheContractKeysInTableColumnOrder} 与
     * {@code RankingWireGoldenTest.Admin} 两处。
     *
     * <p><b>{@code id}／{@code itemId} 是 JSON 数字，与 {@link TopSpotItem#spotId()} 是字符串正好相反</b>，
     * 这个不对称是契约自己的、不是笔误：admin schema 两处都写 {@code type: integer, format: int64}，
     * 而读端点的 {@code spot_id} 契约逐字写着"字符串承载（前端 JS number 精度防御）"。管理台的读回值
     * 要原样填回 PUT/PATCH 的 URL 与请求体，改成字符串会直接破坏那条往返。本变更只做类型化、不做理顺。
     *
     * <p>三个时刻字段取 {@link String}（design D-3，同 {@link HotPostItem#lastReplyAt()}），格式即
     * {@code Instant#toString()}，由 {@code RankingWireGoldenTest} 逐字节锁。{@code updatedAt} 可空但
     * 必须写出（本类不带 {@code @JsonInclude(NON_NULL)}）：{@code RecommendSlot.updatedAt()} 在"构造但
     * 未落库"的中间态是 {@code null}，而契约把 {@code updated_at} 列进视图的 {@code required}；
     * 四条出参都走"写后回读"，实际取到的是库默认值真值（spec「回显库内 {@code updated_at} 真值」）。
     */
    public record RecommendSlotView(@JsonProperty("id") long id,
                                    @JsonProperty("page") String page,
                                    @JsonProperty("slot_key") String slotKey,
                                    @JsonProperty("item_type") String itemType,
                                    @JsonProperty("item_id") long itemId,
                                    @JsonProperty("position") int position,
                                    @JsonProperty("start_at") String startAt,
                                    @JsonProperty("end_at") String endAt,
                                    @JsonProperty("enabled") boolean enabled,
                                    @JsonProperty("updated_at") String updatedAt) {

        /**
         * 映射点是纯字段改名加三次 {@code toString()}，所以与 {@code task.TaskViews.from(Task)} 同形
         * 提供工厂；这与 {@link TopSpotItem} <b>刻意不提供</b> {@code from(SpotRow)} 不矛盾——那边还要
         * 带榜位与 {@code source}，见外壳类类注第 5 段。
         */
        public static RecommendSlotView from(RecommendSlot slot) {
            return new RecommendSlotView(slot.id(), slot.page(), slot.slotKey(), slot.itemType(),
                    slot.itemId(), slot.position(), slot.startAt().toString(), slot.endAt().toString(),
                    slot.enabled(), slot.updatedAt() == null ? null : slot.updatedAt().toString());
        }
    }
}
