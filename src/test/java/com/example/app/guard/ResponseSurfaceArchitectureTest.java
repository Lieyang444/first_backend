package com.example.app.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.springframework.core.annotation.AnnotatedElementUtils.hasAnnotation;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import com.example.app.HelloResponse;
import com.example.app.ai.AssistantDisabled;
import com.example.app.ai.AssistantReply;
import com.example.app.auth.AuditRow;
import com.example.app.auth.AuthDtos;
import com.example.app.auth.AuthVerification;
import com.example.app.auth.UserAccount;
import com.example.app.auth.UserSession;
import com.example.app.auth.UserState;
import com.example.app.guardfixture.GuardFixtures;
import com.example.app.guardfixture.ResponseSurfaceFixtures;
import com.example.app.ranking.RankingError;
import com.example.app.ranking.RankingViews;
import com.example.app.ranking.RecommendSlot;
import com.example.app.task.Task;
import com.example.app.task.TaskFieldErrors;
import com.example.app.task.TaskGone;
import com.example.app.task.TaskPriority;
import com.example.app.task.TaskViews;

/**
 * add-typed-controller-responses §2 —— 全仓出参架构守卫。
 *
 * <p><b>它守什么</b>：一个 handler 的返回类型就是那条端点对外承诺的类型系统。只要还有 handler 的载荷
 * 是 {@code Map<String,Object>} 或 {@code String}，那条端点的键集合就不由任何编译期产物保证——加字段、
 * 漏字段、改键名，编译器一声不响。本变更把弱类型出参换成专用 DTO 之后，"哪些类型可以对外说"必须有
 * 机器判据守着，否则下一个人写 {@code ResponseEntity<Map<String,Object>>} 依然畅通无阻，改造在一个
 * 版本内悄悄回退。判定口径继承 {@code AuthResponseGuardArchitectureTest}（同套判据已在一个域内被
 * 突变测试验证过），不重造。
 *
 * <p><b>与 auth 守卫的两处必须差异，都不是风格问题</b>。
 *
 * <p>① 方法脱选按<b>注解</b>，不按可见性。auth 守卫用 {@code Modifier.isPublic} 当门，本仓生产 handler
 * 大量是<b>包级私有</b>——实测 {@code HomeController#topSpots}、
 * {@code RecommendAdminController#create/list/replace/patch}、{@code AuthController} 的十一条、
 * {@code AuthAdminController} 的四条全都没有 {@code public} 修饰符（写 {@code public} 的只有
 * {@code HelloController#hello}、{@code AssistantController#ping}、{@code TaskController} 的五个 handler
 * 和两个 advice 的 handler）。照抄那道门的结果是：本守卫对 ranking 与 auth <b>一条都扫不到</b>，
 * 而"对 0 条方法断言无违规"恒真——恰是 auth 类注花最大篇幅警告的恒绿，且红在了本变更的正主身上。
 * 改成按 {@link RequestMapping}（含 {@code @GetMapping} 等元注解形态）与
 * {@link ExceptionHandler} 脱选，可见性不再参与判定，顺带把 {@code respond()}／{@code json()}／
 * {@code clientIp()} 这些非出参的私有组装助手天然排除在外。
 *
 * <p>② 类注解多扫一个 {@link RestControllerAdvice}：advice 的 {@code @ExceptionHandler} 也是对外出参，
 * 本变更要具名化的对象里有五条落在它身上。
 *
 * <p>顺带登记（不在本变更处置，见 tasks §2.1 勾选行）：auth 守卫此刻就踩在那道可见性门上，
 * 它的主用例对 {@code AuthController} 与 {@code AuthAdminController} 是空转，非恒绿性目前只靠
 * {@code GuardFixtures} 三条夹具撑着。
 *
 * <p><b>三条继承的教训，逐条落到代码</b>（出处 auth 类注 {@code :36-45}、{@code :76-78}）：判定返回
 * 结构化的 {@code (载荷 Class, 理由 Reason)}，断言不做违规文本子串比对（夹具方法名 {@code leakMap}
 * 含 {@code Map}，曾让子串断言假绿）；夹具住兄弟包 {@code com.example.app.guardfixture}，因为 Spring
 * 扫包递归、夹具只要是本守卫所在包的子包就会被当成生产 handler；夹具根是本守卫唯一的按包排除项，
 * 这条排除由 {@link #theFixtureRootIsNotAnEscapeChannel()} 看守而不是当作理所当然。
 *
 * <p><b>残留缺口，写在这里不隐瞒</b>：① 夹具根的排除靠"最外层类名以 {@code Fixtures} 结尾 + 必须是
 * {@code @RestController} + 不得带业务 stereotype + 必须从 test 输出目录加载"四条围堵，其中命名那条
 * 是约定不是类型系统约束；前四条已经封住"把生产 controller 挪进夹具根"这条路（生产类不可能从
 * {@code test-classes} 加载），但没有封住"在夹具根里写一个叫 {@code XxxFixtures} 的真业务类"。
 * ② 白名单按 {@code Class} 对象登记，同名不同包的类不会被误认；但有人把违规载荷改名为白名单里已有的
 * 名字并放进同一个包，守卫会放行——这一条只能靠 DTO 与 Entity 分离（{@code TECH_SELECTION.md} B5）的
 * 人工评审兜。③ 嵌套包装按 auth 口径递归剥到最内层，所以 {@code ResponseEntity<List<Foo>>} 只看
 * {@code Foo}，"外面套了 List"本身不会被当成违规。
 *
 * <p><b>§4.3 之后新增的缺口</b>（组件层审计把原有缺口收窄，同时开了这几条新的）：
 * ④ 组件层只对 {@code com.example.app.} 前缀内的类型要求登记，第三方与 JDK 类型（{@code Instant}／
 * {@code UUID}／某个库的 {@code Page<T>}）按叶子放行、<b>不递归</b>它们的内部。一个登记进白名单的
 * 第三方类型内部有什么，本守卫看不见；缓解是白名单是逐类点名的闭合清单，登记第三方类型本身就会被
 * 评审看见。⑤ 组件层走 {@code getRecordComponents()}，普通 class 的<b>字段</b>看不见——这一条由
 * {@link #everyWhitelistedPayloadIsARecord()} 挡在登记环节（白名单里有非 record 即红），所以它不再是
 * 静默缺口，但代价是"白名单成员必须写成 record"成了一条约定外的硬约束。
 * ⑥ 组件层不查 {@code String}（否则 {@code List<String> tags} 误伤），因此
 * {@code record Weird(String a, String b)} 这种"全是字符串的怪形状"能过——但它的键集合仍由编译期
 * 组件清单保证，不是本守卫要治的病。
 */
class ResponseSurfaceArchitectureTest {

    /** 生产 base：整个应用根包。唯一的按包排除项是 {@link #FIXTURE_ROOT}。 */
    private static final String BASE_PACKAGE = "com.example.app";

    /** 夹具根，见类注残留缺口 ① 与 {@link #theFixtureRootIsNotAnEscapeChannel()}。 */
    private static final String FIXTURE_ROOT = "com.example.app.guardfixture";

    /**
     * 此刻已合规的出参类型，<b>按 handler 声明包给</b>（design D-3「白名单按包给」）；从这里起步，
     * §3–§7 逐域往里加。
     *
     * <p>为什么是"按包"而不是一个全局集合：全局集合答的是"这个类型在这仓里曾经对外说过"，于是
     * {@code ranking} 的一个 handler 返回 {@code AuthDtos.UserPublic} 也会被判合规——而 design 给的
     * 每域清单（{@code ranking → RankingViews.*}、{@code task → TaskViews.*}、{@code ai →
     * AssistantReply/AssistantDisabled}）要禁的恰恰是这种<b>跨域借用现成 DTO 来交差</b>：借来的类型
     * 不受该域契约约束，改 auth 的视图会连带改到 ranking 的线上形状。键取 handler 的<b>声明包</b>
     * （不是载荷类型的包）：判的是"这个域的对外承诺由哪些类型构成"。
     *
     * <p>一个条目都不预先写：§2 的红单里那 16 条全部来自 {@code ai}／{@code ranking}／{@code task}
     * 三域，它们在改造前一个合规出参都没有，所以这里的条目必须由 §3–§7 随各自的 GREEN 一并登记，
     * 预先填满等于把守卫的红灯提前灭掉。登记进度：{@code ai} 两件（§3）、{@code task} 两件（§4）、
     * {@code ranking} 四件（§5 的两条读接口用三条视图、§6 的四条管理端出参共用一件
     * {@code RecommendSlotView}），§7.2 再补三个错误体（{@code RankingError}／{@code TaskFieldErrors}／
     * {@code TaskGone}）后 16 条全部已结，主用例的未结项为 0。包里出现
     * 新的未知包（比如新增 {@code orders}）默认落空集合，新域必须显式登记才能出参。
     *
     * <p>{@code Void} <b>不</b>列在这里（tasks 2.1 原文列了它，此处按实测偏离并在勾选行登记）：
     * {@link #effectivePayload(Type)} 第一步就把 {@code void}／{@code Void} 折成 {@code null} 并跳过，
     * 白名单永远轮不到判它。auth 类注记录过同形教训——{@code effectivePayload} 里那个"泛型实参为空就
     * 用裸类型"的三元分支被突变测试证明永不可达，于是删掉。一件永不被查询的白名单条目是同一个病的
     * 另一种写法，留着只会让人误以为放行 204 无体端点需要在这里登记。
     *
     * <p>{@code FIXTURE_ROOT} 那条是<b>显式登记</b>而非兜底：夹具的正例（{@code ShapedSurfaceGood}）
     * 要跨包借 {@code HelloResponse}／{@code AuthDtos.UserPublic} 才能构造"合规形状"，按包口径下必须
     * 给它一个具名条目。写在这里而不是给它一个"夹具包免检"的豁免——免检会让夹具根失去它作为
     * "判定函数的靶"的全部价值，而具名清单反而多锁住了"夹具只许说这些类型"。
     * 后面八个 {@code Smuggled*}／{@code LegitNested} 是<b>组件层</b>的靶（§4.3 加出来的，见
     * {@link #addNestedViolations} 的方法注），必须登记才进得了递归：顶层不在白名单的话，判定在
     * 四条顶层判据上就红掉了，压根走不到组件，也就检不出组件里的东西。反过来
     * {@code AssistantReply} <b>不</b>登记在夹具包下——{@code SmuggledForeign} 要打的恰恰是
     * "组件借了别域的具名类型"，把它登记上这条靶就永不为红。
     */
    private static final Map<String, Set<Class<?>>> ALLOWED_BY_PACKAGE = Map.of(
            "com.example.app", Set.of(HelloResponse.class),
            "com.example.app.ai", Set.of(AssistantReply.class, AssistantDisabled.class),
            "com.example.app.auth", Set.of(AuthDtos.UserPublic.class, AuthDtos.TokenPair.class,
                    AuthDtos.Acknowledgement.class),
            // §5.5 转绿两条读接口，§6.2 转绿四条管理端出参。HotPostAuthor 也在册不是多余的：
            // addNestedViolations 对组件层查的是同一份按包白名单，author 这个内嵌视图不落册的话，
            // TopSpotItem/HotPostItem 两条顶层都绿了、递归到 author 仍然判红。
            // §7.2 再各加一件错误体：ranking 的 RankingError、task 的 TaskFieldErrors/TaskGone。
            "com.example.app.ranking", Set.of(RankingViews.TopSpotItem.class,
                    RankingViews.HotPostItem.class, RankingViews.HotPostAuthor.class,
                    RankingViews.RecommendSlotView.class, RankingError.class),
            "com.example.app.task", Set.of(TaskViews.TaskView.class, TaskViews.TaskListView.class,
                    TaskFieldErrors.class, TaskGone.class),
            FIXTURE_ROOT, Set.of(HelloResponse.class, AuthDtos.UserPublic.class,
                    ResponseSurfaceFixtures.SmuggledEnum.class,
                    ResponseSurfaceFixtures.SmuggledMap.class,
                    ResponseSurfaceFixtures.SmuggledObject.class,
                    ResponseSurfaceFixtures.SmuggledOuter.class,
                    ResponseSurfaceFixtures.SmuggledInner.class,
                    ResponseSurfaceFixtures.SmuggledForeign.class,
                    ResponseSurfaceFixtures.SmuggledArray.class,
                    ResponseSurfaceFixtures.LegitNested.class));

    /**
     * 无结构标量清单。单列一条而不是让它们掉进"不在白名单"，是为了堵一个真口子：规格
     * {@code typed-response-surface} 首条 Requirement 明写 {@code String} 与 {@code Object} 作载荷即
     * 违规，但若它们只由"不在白名单"这条判出，那么往 {@link #ALLOWED_BY_PACKAGE} 里加一行 {@code String.class}
     * 就能把它们合法化，守卫全绿而规格已被违反。判在禁用清单里（且这条判据排在白名单之前）之后，
     * "加白名单"这条路被封，唯一的改法是改 handler 的返回类型。
     */
    private static final Set<Class<?>> SCALAR = Set.of(String.class, Object.class);

    /**
     * 显式禁用清单：五件 auth 凭据（口令摘要／会话令牌摘要／验证码摘要／审计新旧状态／锁定前状态）
     * 加三件领域对象与领域枚举（{@code Task}／{@code TaskPriority}／{@code RecommendSlot}）。
     * 逐个点名而不是用"不在白名单"兜，报错才说得出"是哪个类型的哪一件东西不该出去"；领域对象单列
     * 进这一条的理由是它的病灶不是"选错了类型"而是"视图与领域没分开"，违反 {@code TECH_SELECTION.md}
     * B5，§4.3 的突变靶正是它。
     */
    private static final Set<Class<?>> FORBIDDEN = Set.of(
            UserAccount.class, UserSession.class, AuthVerification.class, AuditRow.class, UserState.class,
            Task.class, TaskPriority.class, RecommendSlot.class);

    /**
     * 在册豁免：<b>advice 类</b> → 移交出处与理由。这是与 {@link #ALLOWED_BY_PACKAGE} 不同的另一个概念，刻意
     * 不合并进白名单。
     *
     * <p>白名单答"这个<b>载荷类型</b>可以对外说"；豁免清单答"这个<b>类</b>的 handler 有一笔不在本变更
     * 范围内结算的欠账，且已登记给某个具体变更"。把 {@code AuthApiAdvice} 塞进白名单同样能让守卫变绿，
     * 但会丢掉三件必须留下的东西：移交对象的变更 id、豁免面恰为一个类的断言
     * （{@link #theExemptionSurfaceIsExactlyTheRegisteredAdvice()}）、以及"豁免不再咬住东西时本身判红"
     * 的反向断言（{@link #anExemptionThatNoLongerBitesIsRed()}）。
     *
     * <p>豁免只放行"被扫到之后"的最后一步：扫描对 advice 一视同仁，{@code AuthApiAdvice} 的三条
     * {@code @ExceptionHandler} 照样被扫出、照样进违规清单，只是不计入未结项。规格「豁免清单本身可
     * 审计」那条 Scenario 禁的正是"以包级排除或注释形式豁免"，也就是禁把豁免前移到扫描阶段。
     *
     * <p>键是<b>全限定类名</b>而不是 {@code Class} 对象。直接原因是 {@code AuthApiAdvice} 这个类本身
     * 是包级私有（实测：它和 {@code AuthController}、{@code AuthAdminController}、{@code HomeController}、
     * {@code RecommendAdminController} 五个都没写 {@code public}），跨包连类字面量都写不出来。
     * 顺带的好处是豁免不再能跟着改名悄悄走——类名一改，"被豁免的类必须仍在扫描范围内"那条断言立刻红。
     */
    private static final Map<String, Exemption> EXEMPT = Map.of(
            "com.example.app.auth.AuthApiAdvice", new Exemption("add-error-request-id",
                    "auth 域错误体的 request id 注入归该变更；design D-5 裁决本变更不动 AuthApiAdvice"));

    /**
     * 组件层在册豁免：<b>已白名单 record 的某一件事件</b> → 允许它此刻是 {@code Map<String, String>}。
     * 与 {@link #EXEMPT} 是两套东西，刻意不合并：那条豁免的是"<b>一个 advice</b> 的 handler 有登记在册
     * 的欠账"，本条豁免的是"<b>一个形状的某一件事件</b>的键集合天生开放"——前者会随 {@code
     * add-error-request-id} 落地而作废，后者是契约事实，不会作废。
     *
     * <p><b>为什么需要它</b>（§7.2 实测）：design D-6 原文写着 {@code TaskFieldErrors(Map<String,String>
     * errors)} 能过守卫是因为"它本身是白名单里的具名 record，<b>其内部的 Map 不违规</b>"。这句话在
     * §4.3 给 {@link #addNestedViolations} 加上组件层递归<b>之前</b>是自动成立的（那时只看顶层），
     * 加完就不再成立——登记 {@code TaskFieldErrors} 后守卫仍报两条红：
     * {@code TaskApiAdvice#onFieldError} 与 {@code #onUnreadableBody} 的载荷是 {@code java.util.Map}
     * 判 {@code UNCONTROLLED_MAP}。这是 design 与 §4.3 判据的真实冲突，不是写错了类型。
     *
     * <p><b>为什么不改判据而改豁免</b>：把 {@code addNestedViolations} 第 2 步的 Map 判据整体放宽
     * （例如"组件层的 Map 一律放行"）正是 {@code harness/guardrails.md:9} 禁止的"放宽判据来消红"，
     * 而且会立刻让 {@link #nestedSmugglingsAreCaught()} 的 {@code entry(Map.class, UNCONTROLLED_MAP)}
     * 变红——那条断言就是"组件里的 Map 必须还能判出来"的报警器。窄口径的登记式豁免保留了这个报警器。
     *
     * <p><b>三重的窄</b>，每条都挡住一种滥用：① 键是 {@code (哪个 record, 哪一件组件)} 而不是
     * {@code (哪个 handler, Map)}——豁免属于形状，不属于某条端点，所以新增一条返回裸 {@code Map} 的
     * handler 不会沾光；② 只在<b>键与值都恰为</b> {@code String} 时放行，登记本身不构成放行，
     * 把 {@code errors} 写成 {@code Map<String, Object>}（现成夹具
     * {@link ResponseSurfaceFixtures.SmuggledMap#extra()} 就是这个形状）照样红；③ 只在<b>组件层</b>查询，
     * 顶层的 Map 判据排在白名单之前（见 {@link #violationsOf} 四条判据的顺序），因此没有任何办法用
     * 这张清单把一个直接返回 {@code Map} 的 handler 洗白。
     *
     * <p><b>残留缺口（不隐瞒）</b>：豁免咬住的这件组件不再进递归，所以它的值类型只被"恰为
     * {@code String}"这一条硬条件管，不再走白名单判定。这个缺口被 ② 压到"值类型是 String"，
     * 而 {@code String} 作组件值本来就在 {@link #addNestedViolations} 的口径 ② 里是正当叶子，
     * 所以本条没有真正放过任何新东西。
     */
    private static final Map<Component, ComponentExemption> NESTED_MAP_EXEMPTIONS = Map.of(
            new Component(TaskFieldErrors.class, "errors"), new ComponentExemption(
                    "add-openapi-integration",
                    "errors 的键是字段名、集合开放是契约事实而非类型偷懒（design D-6 原文点名「其内部的 Map 不违规」）"));

    /**
     * 主用例：全仓每个 handler 的载荷类型都必须落在白名单里。§2 交付时这条<b>应当是红的</b>，
     * 红名单就是 §3–§7 的机器验收单，逐域转绿。
     *
     * <p>违规按 {@code 类#方法} 排序，为的是红名单在两次运行间逐字一致——它要被贴进 tasks 勾选行做
     * 交付证据，顺序抖动的清单没法核对"恰为 16 条"这件事。
     */
    @Test
    void everyHandlerSaysOnlyWhitelistedPayload() {
        List<Violation> found = allViolations();
        List<Violation> open = found.stream().filter(v -> !EXEMPT.containsKey(v.owner().getName())).toList();
        int exempted = found.size() - open.size();

        assertThat(open)
                .as("未结出参违规共 %d 条（另有在册豁免 %d 条）", open.size(), exempted)
                .isEmpty();
    }

    /**
     * 反恒真之一：扫描必须真能找到生产 handler 所在的类。"对 0 个类逐条断言无违规"永远为真，
     * 主用例的有效性完全靠这条撑着，所以它要点名到具体类，不能只断一个数量。
     *
     * <p>数量下界取 7 而不是恰为 10：新增 controller 不该把这条打红（那会让人习惯看到红就去改阈值），
     * 真正要钉住的是"这七个 controller 与三个 advice 逐个在结果里"——少一个是扫描器坏了一次。新增生产
     * controller 的登记压力放在白名单上：它的 handler 载荷不在白名单，主用例立刻红。
     */
    @Test
    void theScanActuallyFindsProductionHandlers() {
        List<Class<?>> scanned = productionSurfaceTypes();

        assertThat(scanned).as("扫不到带注解的类，本守卫就是一件恒绿的空转")
                .hasSizeGreaterThanOrEqualTo(7);
        assertThat(names(scanned)).as("七个生产 controller 必须逐个出现在扫描结果里")
                .contains("com.example.app.HelloController",
                        "com.example.app.auth.AuthController",
                        "com.example.app.auth.AuthAdminController",
                        "com.example.app.ai.AssistantController",
                        "com.example.app.ranking.HomeController",
                        "com.example.app.ranking.RecommendAdminController",
                        "com.example.app.task.TaskController");
        assertThat(names(scanned)).as("三个 advice 也必须被扫到，否则 advice 的出参根本无人看守")
                .contains("com.example.app.auth.AuthApiAdvice",
                        "com.example.app.ranking.RankingApiAdvice",
                        "com.example.app.task.TaskApiAdvice");
        assertThat(names(scan(FIXTURE_ROOT))).as("夹具根先要能被扫到，后面那条排除审计才有内容")
                .contains("com.example.app.guardfixture.GuardFixtures$ShapedGood",
                        "com.example.app.guardfixture.ResponseSurfaceFixtures");
    }

    /**
     * 反恒真之二：判定必须真能把已知坏形状拒掉，而且要<b>以它该有的理由</b>拒掉。
     *
     * <p>直接喂夹具类、不经扫描，让"扫描没问题"与"判定没问题"成为两件分别成立的事。断言比对
     * {@code (Class, Reason)} 这一对而不是违规文本子串，出处是 auth 守卫实测过的 {@code leakMap}
     * 假绿事故（夹具方法名含 {@code Map}，删掉"Map 不剥"那两行后子串照样命中、测试照样绿）；
     * 只断类型也不够——auth 侧的突变记录：把 {@code FORBIDDEN.contains} 改成恒假，凭据实体照样因
     * "不在白名单"被拒，类型对得上、只有理由不对。
     */
    @Test
    void theGuardRejectsKnownBadShapesEachWithItsOwnReason() {
        assertThat(reasonsOf(violationsOf(ResponseSurfaceFixtures.ShapedMap.class)))
                .as("两种 Map 都以「键集合不受控」被拒；若把值类型剥出来，Map<String,String> 那条会变绿")
                .containsOnly(entry(Map.class, Reason.UNCONTROLLED_MAP));

        assertThat(reasonsOf(violationsOf(ResponseSurfaceFixtures.ShapedScalar.class)))
                .as("裸 String 与剥包装后剩 String 都判无结构标量，而不是笼统的「没登记在白名单」")
                .containsOnly(entry(String.class, Reason.UNSTRUCTURED_SCALAR));

        assertThat(reasonsOf(violationsOf(ResponseSurfaceFixtures.ShapedDomain.class)))
                .as("凭据实体、领域对象、领域枚举三条病灶要各自点名")
                .containsOnly(
                        entry(UserAccount.class, Reason.FORBIDDEN_TYPE),
                        entry(Task.class, Reason.FORBIDDEN_TYPE),
                        entry(TaskPriority.class, Reason.FORBIDDEN_TYPE));

        assertThat(reasonsOf(violationsOf(ResponseSurfaceFixtures.ShapedUnresolvable.class)))
                .as("通配符解析不出确定类型要落进违规而不是被跳过；"
                        + "第二个条目同时证明 @ExceptionHandler 也被脱选，advice 五条违规走的就是这条路")
                .containsOnly(
                        entry(Object.class, Reason.UNSTRUCTURED_SCALAR),
                        entry(String.class, Reason.UNSTRUCTURED_SCALAR));
    }

    /**
     * 组件层判据的靶（§4.3）。§4.3 的原文实验是：把 {@code TaskView.priority} 改成
     * {@code TaskPriority}，<b>顶层判定与取值域断言两条都不红</b>——按原文"若两条都不红，说明 §2 的
     * 判定或键集断言有一个是虚的，回来修判据而不是放过"，于是加了 {@link #addNestedViolations}，
     * 这条用例就是它对应有意的红灯。
     *
     * <p>断言比的是 {@code (载荷 Class, Reason)} 对，沿用 auth 侧那套：五个靶对应五条不同的病灶，
     * {@code containsOnly} 少一条或多一条都立刻红。两个细节：
     * ① {@code smuggledEnum} 与 {@code smuggledArray} 报到同一个 {@code TaskPriority} 且理由相同，
     * 在 {@link #reasonsOf} 里合并成一个条目（所以断言是五条而不是六条）；数组那条若解包失效会变成
     * {@code Object} 而非 {@code TaskPriority}，与 {@code smuggledObject} 撞上，{@code containsOnly}
     * 当场少一条——这条断言因此顺带守住了数组解包。
     * ② {@code smuggledDeep} 报的是最里面的 {@code Task} 而不是它的直接组件 {@code SmuggledInner}
     * （后者已在夹具白名单里、是合法内嵌），所以断出 {@code Task} 就等于证明递归下到了第二层。
     */
    @Test
    void theGuardAlsoRejectsWhatIsSmuggledInsideComponents() {
        assertThat(reasonsOf(violationsOf(ResponseSurfaceFixtures.ShapedNested.class)))
                .as("顶层已白名单不等于放行：组件里的领域枚举、Map、Object、别域具名 DTO 要各自点名")
                .containsOnly(
                        entry(TaskPriority.class, Reason.FORBIDDEN_TYPE),
                        entry(Map.class, Reason.UNCONTROLLED_MAP),
                        entry(Object.class, Reason.UNSTRUCTURED_SCALAR),
                        entry(Task.class, Reason.FORBIDDEN_TYPE),
                        entry(AssistantReply.class, Reason.NOT_WHITELISTED));
    }

    /**
     * 组件层的正例，卡住一个过头的修法。
     *
     * <p>组件层若照抄顶层的 {@code SCALAR} 口径，{@code List<String> tags} 会判红，§4 刚转绿的 task 域
     * 当场退回红灯（{@code TaskView} 就有这个组件）。这条用例同时守"内嵌白名单视图要能递归进去且
     * 两层都绿"：{@code HelloResponse} 的组件是 {@code String}，递归本身不能变成误伤。
     */
    @Test
    void aCompliantPayloadIsAcceptedThroughItsWholeComponentTree() {
        assertThat(violationsOf(ResponseSurfaceFixtures.ShapedNestedGood.class))
                .as("String 叶子、List<String> 解包、内嵌白名单视图三条都必须放行")
                .isEmpty();
    }

    /**
     * 白名单里的每个类型都必须是 record。
     *
     * <p>它守的是 {@link #addNestedViolations} 的<b>前提</b>：组件层审计走的是
     * {@code getRecordComponents()}，一个用字段写的普通 class 在那里是空集。没有这条断言，
     * 把 {@code TaskView} 从 record 改写成 {@code private String priority;} 加 getter，就能让组件审计
     * 静默失去全部内容——守卫全绿，而它已经不再看任何东西。这正是 auth 类注反复警告的恒绿形态：
     * 判据还在，只是再也取不到输入。
     *
     * <p>断在清单上而不是断在被扫到的载荷上，因为这是<b>登记</b>环节的约束：新增白名单条目时当场红，
     * 不用等到有人真写出一条夹带端点。
     */
    @Test
    void everyWhitelistedPayloadIsARecord() {
        List<String> notRecords = ALLOWED_BY_PACKAGE.values().stream()
                .flatMap(Set::stream)
                .filter(type -> !type.isRecord())
                .map(Class::getName)
                .sorted()
                .toList();

        assertThat(notRecords)
                .as("白名单载荷必须是 record，否则组件层审计取不到它的任何组件（见 recordComponents 注）")
                .isEmpty();
    }

    /**
     * 正例必须放行，否则上面四条红可能只是恒红。单独成条而不是并进坏形状用例：这样"把无体响应误判成
     * 违规"这类突变的红只落在这里，一条突变对应一处红，指认得出是哪条判据坏了。
     */
    @Test
    void aWhitelistedPayloadAndABodylessResponseAreBothAccepted() {
        assertThat(violationsOf(ResponseSurfaceFixtures.ShapedSurfaceGood.class))
                .as("白名单出参与 void、ResponseEntity<Void> 两种无体响应都必须放行")
                .isEmpty();
    }

    /**
     * 豁免面可审计（规格「豁免清单本身可审计、不可静默扩大」Scenario）。
     *
     * <p>断的是<b>清单本身</b>：恰为一个类、且每一项都写得出移交对象的变更 id 与理由。移交出处不是
     * 注释而是 {@link Exemption} 的构造参数——空串过不去这条断言，所以"先加豁免、以后补说明"这条路
     * 走不通，而"顺手多豁免一个类"会直接让 {@code containsExactly} 红。
     */
    @Test
    void theExemptionSurfaceIsExactlyTheRegisteredAdvice() {
        assertThat(EXEMPT.keySet()).as("豁免面恰为一个类；新增豁免必须先登记移交对象变更 id 与理由")
                .containsExactly("com.example.app.auth.AuthApiAdvice");
        EXEMPT.forEach((advice, exemption) -> {
            assertThat(exemption.handoffChangeId())
                    .as("%s 的豁免缺移交对象变更 id", advice).isNotBlank();
            assertThat(exemption.reason())
                    .as("%s 的豁免缺理由", advice).isNotBlank();
            assertThat(byName(advice).isAnnotationPresent(RestControllerAdvice.class))
                    .as("豁免清单只给 advice 用，controller 的欠账不认豁免")
                    .isTrue();
        });
    }

    /**
     * 反向的一条：豁免必须还咬得住东西。被豁免的类要真被扫到、真在扫描里产出违规，且违规只来自
     * advice 方法。
     *
     * <p>没有这条，豁免清单会在 {@code add-error-request-id} 把 {@code AuthApiAdvice} 具名化之后继续
     * 挂着，变成一条没人知道已经作废的口子——而它的存在本身会让下一个人以为"这里可以豁免"。
     * {@code isNotEmpty} 就是那声警报：它红的意思是"这条豁免不再挡任何事了，删掉它"。
     */
    @Test
    void anExemptionThatNoLongerBitesIsRed() {
        assertThat(names(scan(BASE_PACKAGE)))
                .as("被豁免的 advice 必须仍在扫描范围内，豁免不得前移到扫描阶段")
                .containsAll(EXEMPT.keySet());

        List<Violation> blocked = allViolations().stream()
                .filter(v -> EXEMPT.containsKey(v.owner().getName()))
                .toList();
        assertThat(blocked).as("在册豁免没挡住任何违规＝它已作废，应删掉这条豁免而不是留着")
                .isNotEmpty();
    }

    /**
     * 组件层豁免面可审计，与 {@link #theExemptionSurfaceIsExactlyTheRegisteredAdvice()} 同形。
     *
     * <p>断在<b>清单本身</b>：恰为一件组件、移交出处与理由都非空、载荷本身必须已在按包白名单里
     * （先让形状合规，才谈得上它的某一件事件开放），且指向的组件必须真实存在——否则这条豁免
     * 从登记那天起就是空转，而它的存在会让下一个人以为"这里可以豁免 Map"。
     */
    @Test
    void theNestedWaiverSurfaceIsExactlyTheRegisteredComponent() {
        assertThat(NESTED_MAP_EXEMPTIONS.keySet())
                .as("组件层豁免面恰为一件组件；新增必须先登记移交出处与理由")
                .containsExactly(new Component(TaskFieldErrors.class, "errors"));
        NESTED_MAP_EXEMPTIONS.forEach((component, exemption) -> {
            String where = component.carrier().getSimpleName() + '.' + component.component();
            assertThat(exemption.handoffChangeId()).as("%s 的豁免缺移交出处", where).isNotBlank();
            assertThat(exemption.reason()).as("%s 的豁免缺理由", where).isNotBlank();
            assertThat(allowedFor(component.carrier()))
                    .as("%s 的宿主 record 本身不在按包白名单里——组件层豁免不给未合规的形状开口子", where)
                    .contains(component.carrier());
            assertThat(componentOf(component.carrier(), component.component()))
                    .as("%s 在这件 record 上不存在，这条豁免是空转", where).isPresent();
        });
    }

    /**
     * 组件层豁免的反向断言，与 {@link #anExemptionThatNoLongerBitesIsRed()} 同形，外加一条真对照。
     *
     * <p>前半：豁免必须还咬得住东西。若 {@code errors} 哪天被换成具名视图类型，这条豁免就再也不挡任何事，
     * {@code isTrue} 会红，意思是"删掉它，别留着让人以为组件里可以随便放 Map"。
     *
     * <p>后半是<b>对照靶</b>，它才是这条用例的关键：拿现成的 {@code SmuggledMap.extra}
     * （声明为 {@code Map<String, Object>}）验证豁免<b>咬不到</b>它——既没登记、值类型也不是
     * {@code String}。它红的意思是"豁免的口径松到了能顺手放过 {@code Map<String, Object>}"，
     * 那正是 {@link #nestedSmugglingsAreCaught()} 唯一守着的洞。
     */
    @Test
    void aNestedWaiverThatNoLongerBitesIsRed() {
        NESTED_MAP_EXEMPTIONS.keySet().forEach(component -> {
            RecordComponent registered = componentOf(component.carrier(), component.component())
                    .orElseThrow(() -> new AssertionError("豁免指向的组件不存在: " + component));
            assertThat(aRegisteredTextMapWaiverBites(component.carrier(), registered))
                    .as("%s 已不是 Map<String,String>，这条豁免作废了，应删掉而不是留着", component)
                    .isTrue();
        });

        RecordComponent extra = componentOf(ResponseSurfaceFixtures.SmuggledMap.class, "extra")
                .orElseThrow(() -> new AssertionError("对照靶 SmuggledMap.extra 不在了，本用例失去意义"));
        assertThat(isTextMap(extra.getGenericType()))
                .as("Map<String,Object> 不满足「值恰为 String」：登记本身不构成放行").isFalse();
        assertThat(aRegisteredTextMapWaiverBites(ResponseSurfaceFixtures.SmuggledMap.class, extra))
                .as("未登记的 Map 组件必须仍然判红——组件层 Map 判据没被豁免掏空").isFalse();
    }

    /**
     * §2.4 夹具根不是逃逸通道。生产扫描按包排除 {@link #FIXTURE_ROOT}，这条排除是本守卫唯一的
     * 静默跳过，所以它自己必须被一条断言看住，而不是写在常量里就当作没人会滥用。
     *
     * <p>四道围堵，前两道管"排除对不对"，后两道管"什么算夹具"：
     * ① 夹具根确实被扫到（否则后面三条都是空转）；② 生产扫描结果与夹具根无交集；
     * ③ 夹具根内每个类的<b>最外层</b>类名以 {@code Fixtures}／{@code Fixture} 结尾，且不得带 bean
     * stereotype，且其 {@code @RestController} 不得带任何方法映射（带映射就会在每个
     * {@code @SpringBootTest} 里注册真路由）；④ <b>双向</b>核对加载来源：夹具根内的类必须来自
     * {@code test-classes}，生产扫描到的类必须<b>不</b>来自 {@code test-classes}。
     *
     * <p>第④道是这四条里唯一不靠命名的那条：{@code src/main} 里的类只可能编译进
     * {@code target/classes}，所以"把一个真 controller 挪进夹具根让它别报红"这条路会直接被这条打断。
     *
     * <p><b>残留缺口（不隐瞒）</b>：命名判据看的是最外层类名，而 {@code GuardFixtures.ShapedGood} 这类
     * 嵌套类自身的 simple name 是 {@code ShapedGood}，并不以 {@code Fixture} 结尾——tasks 2.4 原文
     * "每个类的 simple name 以 Fixture 结尾"在既有夹具上就不成立，这里按实测改成看最外层，并在此登记
     * 这个偏离。仍然没堵住的那一条是：在夹具根里新建一个名叫 {@code XxxFixtures} 的真业务类，
     * 它能同时过①②③④。要再收一步就得把夹具根的成员做成封闭清单，代价是每次加夹具都要改守卫，
     * 本变更选择把缺口写在这里。
     */
    @Test
    void theFixtureRootIsNotAnEscapeChannel() {
        List<Class<?>> scanned = scan(BASE_PACKAGE);
        List<Class<?>> excluded = scanned.stream()
                .filter(each -> each.getName().startsWith(FIXTURE_ROOT + "."))
                .toList();

        assertThat(excluded).as("夹具根没被扫到，下面三条判据就都是空转").isNotEmpty();
        assertThat(productionSurfaceTypes()).as("生产扫描不得含夹具根里的任何类")
                .doesNotContainAnyElementsOf(excluded);

        for (Class<?> each : allClassesIn(FIXTURE_ROOT)) {
            assertThat(outermost(each).getSimpleName())
                    .as("夹具根内的类必须按夹具命名，否则它是藏在排除项里的生产代码：" + each.getName())
                    .matches(".*Fixtures?");
            assertThat(Arrays.stream(each.getAnnotations())
                    .map(annotation -> annotation.annotationType().getName())
                    .filter(BEAN_STEREOTYPES::contains)
                    .toList())
                    .as("夹具根内不得有 bean stereotype：" + each.getName()).isEmpty();
            if (each.isAnnotationPresent(RestController.class)) {
                assertThat(handlerMethods(each))
                        .as("夹具根内的 @RestController 不得带 handler 方法，否则夹具会在每个"
                                + "@SpringBootTest 里注册成真路由：" + each.getName())
                        .isEmpty();
            }
            assertThat(locationOf(each))
                    .as("夹具必须来自测试输出目录：" + each.getName()).contains("test-classes");
        }

        for (Class<?> each : productionSurfaceTypes()) {
            assertThat(locationOf(each))
                    .as("生产扫描到的类不得来自测试输出目录：" + each.getName()).doesNotContain("test-classes");
        }
    }

    /** 夹具根内允许出现的类必须不是 Spring bean；判直接注解，{@code @RestController} 的元注解链不算。 */
    private static final Set<String> BEAN_STEREOTYPES = Set.of(
            "org.springframework.stereotype.Component",
            "org.springframework.stereotype.Service",
            "org.springframework.stereotype.Repository",
            "org.springframework.context.annotation.Configuration",
            "org.springframework.web.bind.annotation.Controller",
            "org.springframework.web.bind.annotation.RestControllerAdvice");

    /** 全仓（已扣除夹具根）出参面的违规清单，按 {@code 类#方法#载荷} 排序，见主用例的排序说明。 */
    private static List<Violation> allViolations() {
        List<Violation> found = new ArrayList<>();
        for (Class<?> surface : productionSurfaceTypes()) {
            found.addAll(violationsOf(surface));
        }
        found.sort(null);
        return found;
    }

    /** 生产出参面 = 整个 base 按注解扫，唯一的按包排除项是夹具根（由 §2.4 那条断言看守）。 */
    private static List<Class<?>> productionSurfaceTypes() {
        return scan(BASE_PACKAGE).stream()
                .filter(each -> !each.getName().startsWith(FIXTURE_ROOT + "."))
                .toList();
    }

    /**
     * 一个类里所有出参方法的类型违规；空即合法。
     *
     * <p>四个分支的顺序有意义。标量排在最前：它是"往白名单加一行 {@code String.class}"这条合法化路径
     * 的唯一拦路虎。禁用清单其次：报错要能点名"哪个凭据/领域对象泄漏"，这比"不在白名单"具体。
     * {@code Map} 单独成条而不是并进白名单缺失，因为它的病灶不是"选错了类型"而是"键集合根本不受类型
     * 约束"，报错必须说出后者。
     *
     * <p>四条都不命中（＝顶层已白名单）不等于放行，还要审它的<b>组件</b>，见
     * {@link #addNestedViolations}。这一段是 §4.3 逼出来的：本方法原本只看顶层，于是
     * {@code record TaskView(String priority)} 改成 {@code record TaskView(TaskPriority priority)}
     * 全仓不红——把整个域改造的有效性押在了"顶层类型选对、里面随便装"这个不成立的假设上。
     */
    private static List<Violation> violationsOf(Class<?> owner) {
        List<Violation> violations = new ArrayList<>();
        for (Method method : handlerMethods(owner)) {
            Class<?> payload = effectivePayload(method.getGenericReturnType());
            if (payload == null) {
                continue; // void／ResponseEntity<Void>：无体响应不受白名单约束
            }
            if (SCALAR.contains(payload)) {
                violations.add(new Violation(owner, method.getName(), payload, Reason.UNSTRUCTURED_SCALAR));
            } else if (FORBIDDEN.contains(payload)) {
                violations.add(new Violation(owner, method.getName(), payload, Reason.FORBIDDEN_TYPE));
            } else if (Map.class.isAssignableFrom(payload)) {
                violations.add(new Violation(owner, method.getName(), payload, Reason.UNCONTROLLED_MAP));
            } else if (!allowedFor(owner).contains(payload)) {
                violations.add(new Violation(owner, method.getName(), payload, Reason.NOT_WHITELISTED));
            } else {
                // 每个 handler 一套 visited：跨 handler 复用会把第二条端点的夹带漏掉。
                addNestedViolations(owner, method.getName(), payload, new LinkedHashSet<>(), violations);
            }
        }
        return violations;
    }

    /**
     * 已白名单载荷的<b>组件层</b>审计：递归 record 组件（含数组与 {@code List<T>} 的元素类型），
     * 命中禁用清单／{@code Map}／跨域借用就在<b>该 handler</b> 名下判红。
     *
     * <p><b>为什么必须有这一步</b>（§4.3 实测，出处 tasks 4.3 原文）：把
     * {@code TaskView.priority} 从 {@code String} 改成 {@code TaskPriority} 之后，取值域断言与守卫
     * <b>两条都不红</b>——顶层载荷仍是白名单里的 {@code TaskView}，组件里躺着领域枚举无人过问。
     * 那意味着 §2 的判据是虚的，按原文要求"回来修判据而不是放过"，于是有了本方法。修完后同一个突变
     * 报出 {@code TaskController#… FORBIDDEN_TYPE}。
     *
     * <p>三条口径，都不是随手定的：
     *
     * <p>① <b>组件层也查按包白名单</b>（第 5 步）。只查禁用清单是不够的：有人新写一个
     * {@code TaskDraft} 塞进组件，它既不在 {@link #FORBIDDEN}（那是逐个点名的清单）也不在顶层判定里
     * 出现，就照样溜过去。组件层复用同一份 {@link #allowedFor}，"这个域的对外承诺由哪些类型构成"
     * 于是对整棵载荷树成立，而不只对最外层成立。代价是嵌套视图也要显式登记（{@code task} 域现有
     * {@code TaskListView → List<TaskView>} 已登记，不构成额外负担）。
     *
     * <p>② <b>组件层不查 {@code String}</b>。{@code SCALAR} 判的是"整个载荷是一个无结构标量"，
     * 而 {@code List<String> tags} 里的 {@code String} 是正当叶子——照抄顶层口径会把 §4 刚转绿的
     * task 域重新打红。{@code Object} 例外：组件是 {@code Object} 就是往结构化载荷里嵌了一个
     * 无结构洞，与整载荷是 {@code Object} 同罪，所以第 3 步单判它。
     *
     * <p>③ <b>只对本仓包内的类型递归并要求登记</b>；{@code String}／{@code Instant}／{@code UUID}
     * 这类 JDK 与框架类型按叶子放行（第 4 步）。它们不可能出现在按包具名白名单里，要求登记等于
     * 要求把 {@code java.time.Instant} 写进 {@code task} 域清单，那是噪声不是契约。
     *
     * <p><b>{@code visited} 只为终止递归</b>（自引用视图如 {@code record Node(List<Node> children)}
     * 会无限展开），不承担去重以外的语义：它在每个 handler 处新建，所以同一条夹带在两条端点上会
     * 报两条红。
     */
    private static void addNestedViolations(Class<?> owner, String method, Class<?> type,
                                            Set<Class<?>> visited, List<Violation> out) {
        if (!visited.add(type)) {
            return;
        }
        if (FORBIDDEN.contains(type)) {
            out.add(new Violation(owner, method, type, Reason.FORBIDDEN_TYPE));
        } else if (Map.class.isAssignableFrom(type)) {
            out.add(new Violation(owner, method, type, Reason.UNCONTROLLED_MAP));
        } else if (type == Object.class) {
            out.add(new Violation(owner, method, type, Reason.UNSTRUCTURED_SCALAR));
        } else if (!type.getName().startsWith(BASE_PACKAGE + ".")) {
            return; // 第 4 步：JDK／框架类型按叶子放行，见方法注 ③
        } else if (!allowedFor(owner).contains(type)) {
            out.add(new Violation(owner, method, type, Reason.NOT_WHITELISTED));
        } else {
            for (RecordComponent component : recordComponents(type)) {
                if (aRegisteredTextMapWaiverBites(type, component)) {
                    continue; // 组件层在册豁免，三重的窄见 NESTED_MAP_EXEMPTIONS 注
                }
                Class<?> nested = effectivePayload(component.getGenericType());
                if (nested != null) {
                    addNestedViolations(owner, method, nested, visited, out);
                }
            }
        }
    }

    /**
     * 组件层在册豁免是否<b>正好</b>咬住这个组件：登记对得上、且声明类型恰是 {@code Map<String, String>}。
     * 两个条件缺一不可，理由见 {@link #NESTED_MAP_EXEMPTIONS} 的"三重的窄"。
     */
    private static boolean aRegisteredTextMapWaiverBites(Class<?> carrier, RecordComponent component) {
        return NESTED_MAP_EXEMPTIONS.containsKey(new Component(carrier, component.getName()))
                && isTextMap(component.getGenericType());
    }

    /**
     * 声明类型是否<b>恰为</b> {@code Map<String, String>}——键和值都必须正好是 {@code String}，
     * 多一个类型实参、值换成 {@code Object} 都不算。
     *
     * <p>这条独立成方法不只是为了好读：它让"值类型"这个条件能被数据驱动地反向验证。
     * {@link ResponseSurfaceFixtures.SmuggledMap#extra()} 声明的是 {@code Map<String, Object>}，
     * {@link #aNestedWaiverThatNoLongerBitesIsRed()} 拿它当靶断言本方法为 {@code false}，
     * 等于证明"即便有人把 {@code errors} 登记进清单、只要它写成 {@code Map<String, Object>} 就照样红"。
     */
    private static boolean isTextMap(Type declared) {
        return declared instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw
                && Map.class.isAssignableFrom(raw)
                && Arrays.equals(parameterized.getActualTypeArguments(), new Type[] {String.class, String.class});
    }

    /**
     * record 组件；非 record 返回空数组。
     *
     * <p>{@link Class#getRecordComponents()} 对非 record 返回的是 {@code null} 而不是空数组，
     * 直接遍历会 NPE。这里刻意不 NPE 也不静默放行得毫无痕迹——"白名单里的类型必须是 record"
     * 由 {@link #everyWhitelistedPayloadIsARecord()} 单独钉死：那是静态清单上的断言，比在递归里
     * 补一条运行时分支更早、更直白，也不会让"有人把 DTO 从 record 改成 class"退化成一次静默少扫。
     */
    private static RecordComponent[] recordComponents(Class<?> type) {
        RecordComponent[] components = type.getRecordComponents();
        return components == null ? new RecordComponent[0] : components;
    }

    /** 按名字取 record 组件，供豁免清单自检用；空 {@link Optional} 意思是"这条豁免指向一个不存在的东西"。 */
    private static Optional<RecordComponent> componentOf(Class<?> record, String name) {
        return Arrays.stream(recordComponents(record)).filter(c -> c.getName().equals(name)).findFirst();
    }

    /**
     * 该 handler 所属域的具名出参清单；未登记的包一律空集（新域必须显式登记才能对外出参）。
     *
     * <p>取 {@code owner.getPackageName()} 而不是 {@code payload.getPackageName()}：{@code owner} 是
     * handler 的声明类，"谁能说这句话"由它定；载荷类型的出处不参与判定，所以把 {@code UserPublic}
     * 复制一份挪进 {@code ranking} 包也照样红——它不在 {@code ranking} 的清单里。
     */
    private static Set<Class<?>> allowedFor(Class<?> owner) {
        return ALLOWED_BY_PACKAGE.getOrDefault(owner.getPackageName(), Set.of());
    }

    /**
     * 出参面的方法脱选：按<b>注解</b>，不按可见性——理由见类注 ①（生产 handler 大量是包级私有，
     * 拿 {@code isPublic} 当门会让本守卫在 ranking 与 auth 两个包恒绿）。
     *
     * <p>{@link RequestMapping} 用 {@code AnnotatedElementUtils} 判而不是 {@code isAnnotationPresent}：
     * {@code @GetMapping} 们是它的<b>元注解</b>形态，{@code isAnnotationPresent} 看不见元注解，
     * 用它会导致七条 {@code @GetMapping} 全部漏网、只剩 {@code @RequestMapping} 直接标注的方法。
     * {@link ExceptionHandler} 同理一并走元注解查找。synthetic/bridge 跳过：协变覆写产生的桥接方法
     * 会把同一条出参计两次。
     */
    private static List<Method> handlerMethods(Class<?> owner) {
        List<Method> handlers = new ArrayList<>();
        for (Method method : owner.getDeclaredMethods()) {
            if (method.isSynthetic() || method.isBridge()) {
                continue;
            }
            if (hasAnnotation(method, RequestMapping.class) || hasAnnotation(method, ExceptionHandler.class)) {
                handlers.add(method);
            }
        }
        return handlers;
    }

    /**
     * 断言投影：载荷类型 → 被拒理由。文本形式不承担断言职责，理由见类注里的 {@code leakMap} 假绿事故。
     */
    private static Map<Class<?>, Reason> reasonsOf(List<Violation> violations) {
        Map<Class<?>, Reason> reasons = new LinkedHashMap<>();
        for (Violation violation : violations) {
            Reason previous = reasons.put(violation.payload(), violation.reason());
            // 同一个类型被两个方法返回而理由不同，会让上面的 containsOnly 静默少一项。宁可这里立刻炸。
            if (previous != null && previous != violation.reason()) {
                throw new IllegalStateException("同一定义重复且理由不同，断言会失真: " + violation);
            }
        }
        return reasons;
    }

    /**
     * 把 {@code ResponseEntity<Task>} 这类包装剥到真正出去的载荷类型。
     *
     * <p>{@code Map} <b>不剥</b>：直接把 {@code Map} 本身交回去，让调用处判它违规。剥成值类型会把
     * {@code Map<String,String>} 读成 {@code String} 而报"不在白名单"——报错方向错，而这里的要点恰恰
     * 是"键集合不受控"这件事本身（auth 侧同一判据，且 {@code ShapedMap} 的第二条夹具专门守它）。
     *
     * <p>参数化类型<b>不检查</b> {@code getActualTypeArguments()} 是否为空：裸类型在反射里是
     * {@code Class} 而非 {@code ParameterizedType}，进到这一分支就必然至少有一个实参。auth 侧的突变
     * 测试证明那个三元分支永不可达，照抄进来只会让人误以为裸类型已被处理。
     *
     * <p>数组按<b>元素类型</b>判（{@code Task[]} 的病灶是 {@code Task}，不是"有个数组"）：递归取
     * {@code getComponentType()} 顺带覆盖多维。这一分支是 §4.3 组件审计要用的——组件写成
     * {@code TaskPriority[] prios} 时，没有它就会被最后的兜底行读成 {@code Object}，报错方向错
     * （报"无结构标量"而不是"领域枚举泄漏"），点名点不到真凶。
     */
    private static Class<?> effectivePayload(Type type) {
        if (type instanceof Class<?> raw) {
            if (raw == void.class || raw == Void.class) {
                return null;
            }
            return raw.isArray() ? effectivePayload(raw.getComponentType()) : raw;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            if (Map.class.isAssignableFrom(raw)) {
                return raw;
            }
            return effectivePayload(parameterized.getActualTypeArguments()[0]);
        }
        // 通配符、类型变量等解析不出确定类型：交一个不可能在白名单里的类型出去，让它红。
        return Object.class;
    }

    /** 按 {@code @RestController} 与 {@code @RestControllerAdvice} 扫包；后者是 advice 五条违规的来源。 */
    private static List<Class<?>> scan(String basePackage) {
        return scanPackage(basePackage,
                RestController.class.getName(), RestControllerAdvice.class.getName());
    }

    /** 夹具根内的全部类（不看注解），供 §2.4 那条"包里没有业务代码"的判据用。 */
    private static List<Class<?>> allClassesIn(String basePackage) {
        return load(scannerFor(Set.of()).findCandidateComponents(basePackage));
    }

    /** 用 Spring 自己的扫描器按注解名取类，理由见 {@link #scannerFor(Set)}。 */
    private static List<Class<?>> scanPackage(String basePackage, String... annotationNames) {
        return load(scannerFor(Set.of(annotationNames)).findCandidateComponents(basePackage));
    }

    /**
     * 扫描器的两处覆盖，各堵一个"静默少扫"的实测坑，都必须保留。
     *
     * <p>① {@code isCandidateComponent(AnnotatedBeanDefinition)} 只看 {@code isConcrete()}：默认实现还
     * 要求 {@code independent}，而测试夹具里的 static 嵌套类不满足它，会让反恒真夹具静默扫不到，
     * 把恒绿重新放回来（auth 侧实测教训，原样继承）。
     *
     * <p>② {@code isCandidateComponent(MetadataReader)} 自己判定，<b>因而绕开了默认的
     * {@code @Conditional} 评估</b>。这里不覆写它就会静默少扫：实测 {@code AuthController} 与
     * {@code AuthAdminController} 各带一条
     * {@code @ConditionalOnProperty(prefix = "auth.code", name = "secret")}，在没有属性环境的裸扫描器里
     * 条件不成立 → 两个类<b>无声地从候选清单里消失</b>，扫出来的生产类从 10 个变成 8 个，主用例对它们
     * 一句判定都没做还是绿的（靠 {@link #theScanActuallyFindsProductionHandlers()} 那条才暴露）。
     * 装配条件管的是"这个 bean 会不会被注册"，与本守卫判的"它对外承诺什么类型"无关：一个有条件注解的
     * controller 该具名还得具名，条件不满足只是让它此刻不存在，不是让它免于审查。
     *
     * <p>为什么是覆写这个方法而不是去找条件开关：spring-context 7.1.0（实测 {@code dependency:tree}，
     * 且反射枚举该类全部 protected 方法确认）<b>没有</b> {@code isConditionMatch} 这个钩子——条件评估
     * 已经折进 {@code isCandidateComponent(MetadataReader)} 内部，外部无从干预。而 {@code includeFilters}
     * 是私有字段，覆写后也读不到，所以判定条件由 {@code annotationNames} 自己带着走：空集表示全收。
     */
    private static org.springframework.context.annotation
            .ClassPathScanningCandidateComponentProvider scannerFor(Set<String> annotationNames) {
        return new org.springframework.context.annotation
                .ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(MetadataReader metadataReader) {
                if (annotationNames.isEmpty()) {
                    return true;
                }
                var metadata = metadataReader.getAnnotationMetadata();
                return annotationNames.stream().anyMatch(metadata::hasAnnotation);
            }

            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
                return definition.getMetadata().isConcrete();
            }
        };
    }

    private static List<Class<?>> load(Iterable<BeanDefinition> found) {
        List<Class<?>> classes = new ArrayList<>();
        for (BeanDefinition definition : found) {
            try {
                classes.add(Class.forName(definition.getBeanClassName()));
            } catch (ClassNotFoundException error) {
                throw new IllegalStateException("扫到类但加载失败: " + definition.getBeanClassName(), error);
            }
        }
        return classes;
    }

    /**
     * 类名投影。点名生产出参面时用它而不是类字面量，因为其中五个类是<b>包级私有类</b>（实测：
     * {@code AuthController}／{@code AuthAdminController}／{@code AuthApiAdvice}／{@code HomeController}／
     * {@code RecommendAdminController}），从本包连 {@code X.class} 都写不出来。代价是改名不会让这一条
     * 编译失败，但会让它红——而且 {@link #anExemptionThatNoLongerBitesIsRed()} 那条用的是同一个名字，
     * 类改名时豁免清单也会一起红，不存在"改了名豁免还在悄悄生效"。
     */
    private static List<String> names(List<Class<?>> types) {
        return types.stream().map(Class::getName).toList();
    }

    /** 按名加载，失败即抛：宁可测试因为一句明确的 {@code IllegalStateException} 红，不要静默跳过。 */
    private static Class<?> byName(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException("在册豁免指向的类不存在或不可加载: " + name, error);
        }
    }

    /** 最外层类：夹具的命名判据看的是外壳，嵌套类自身的 simple name（如 {@code ShapedGood}）不作数。 */
    private static Class<?> outermost(Class<?> type) {
        Class<?> current = type;
        while (current.getEnclosingClass() != null) {
            current = current.getEnclosingClass();
        }
        return current;
    }

    /**
     * 类的加载来源。§2.4 用它做双向核对：夹具必须来自 {@code test-classes}，生产扫描到的类必须不是。
     * {@code src/main} 下的类只可能编译进 {@code target/classes}，所以"把真 controller 挪进夹具根
     * 让它别报红"这条路在这条断言上打断，不依赖任何命名约定。
     */
    private static String locationOf(Class<?> type) {
        var url = type.getClassLoader().getResource(type.getName().replace('.', '/') + ".class");
        assertThat(url).as("类加载来源定位不到，无法核对夹具/生产归属：" + type.getName()).isNotNull();
        return url.toString();
    }

    /**
     * 一条判定结果：出问题的类与方法、被判定的载荷类型、它触发了哪条判据。
     *
     * <p>{@code payload} 是 {@code Class}、{@code reason} 是枚举，两者都不经过文本匹配。
     * {@code Comparable} 只为让主用例的红名单逐字稳定，交付时要把它贴进 tasks 勾选行核对条数。
     */
    private record Violation(Class<?> owner, String method, Class<?> payload, Reason reason)
            implements Comparable<Violation> {

        @Override
        public int compareTo(Violation other) {
            return comparisonKey().compareTo(other.comparisonKey());
        }

        private String comparisonKey() {
            return owner.getName() + '#' + method + '#' + payload.getName();
        }

        @Override
        public String toString() {
            return owner.getName() + '#' + method + " 的载荷是 " + payload.getName() + "：" + reason.explanation();
        }
    }

    /** 四条判据各说不同的事；断言比对枚举而不是文案，改文案不会误伤断言，判据错位则立刻红。 */
    private enum Reason {

        UNSTRUCTURED_SCALAR("载荷是无结构标量，键集合由运行期拼装决定，编译期无从约束"),
        FORBIDDEN_TYPE("返回显式禁用类型：凭据携带件或领域对象"),
        UNCONTROLLED_MAP("键集合不受控，等于放弃出参白名单"),
        NOT_WHITELISTED("不在具名视图类型白名单内");

        private final String explanation;

        Reason(String explanation) {
            this.explanation = explanation;
        }

        String explanation() {
            return explanation;
        }
    }

    /**
     * 一条在册豁免：移交对象的变更 id + 理由。
     *
     * <p>两个字段都是 {@code final} 构造参数而不是注释，因为
     * {@link #theExemptionSurfaceIsExactlyTheRegisteredAdvice()} 要断它们非空——写在注释里的移交出处
     * 没人会被红提醒去补。
     */
    private record Exemption(String handoffChangeId, String reason) {
    }

    /**
     * 组件层豁免的键：哪个 record 的哪一件组件。
     *
     * <p>刻意<b>不带</b> handler：豁免属于形状而不是某条端点，所以"哪个 handler 返回了它"不参与判定，
     * {@code TaskApiAdvice} 的两条端点共用同一条登记。反过来这也挡住了另一种滥用——想靠登记一条
     * {@code (TaskApiAdvice, "anything")} 来放行该 handler 的整个载荷是做不到的，键必须精确到组件名。
     */
    private record Component(Class<?> carrier, String component) {

        @Override
        public String toString() {
            return carrier.getSimpleName() + '.' + component + "()";
        }
    }

    /** 一条组件层豁免的登记内容，与 {@link Exemption} 同形：移交出处与理由都是构造参数而非注释。 */
    private record ComponentExemption(String handoffChangeId, String reason) {
    }
}
