package com.example.app.guardfixture;

import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import com.example.app.HelloResponse;
import com.example.app.ai.AssistantReply;
import com.example.app.auth.AuthDtos;
import com.example.app.auth.UserAccount;
import com.example.app.task.Task;
import com.example.app.task.TaskPriority;

/**
 * add-typed-controller-responses §2.3 —— 全仓出参守卫的判定夹具。
 *
 * <p>住在 {@code com.example.app.guardfixture} 这个<b>唯一的</b>夹具根里，理由与
 * {@link GuardFixtures} 类注记录的实测教训同源：Spring 扫包递归，而本守卫的生产 base 是整个
 * {@code com.example.app}，所以坏形状只要在这个 base 里就一定会被扫到。刻意<b>不</b>搬到
 * {@code com.example.app} 之外：搬出去就要再造第二个夹具根，生产扫描反而多出一条无人看守的排除项；
 * 现状是"一个夹具根 + 一条按包排除 + 守卫里那条排除审计把这条排除看死"。
 *
 * <p>与 {@link GuardFixtures} 分文件而不是往它里面加方法：那个文件的每个方法名与返回类型都被
 * {@code AuthResponseGuardArchitectureTest} 的三条反恒真用例逐对象依赖，动它等于同时改动另一道守卫
 * 的断言语义。分文件后两套夹具各自独立，谁被突变打红都指认得出。
 *
 * <p><b>外壳类与嵌套类的注解故意不对称</b>，这是本文件最不显然的一处设计，理由是路由污染：
 * {@code ResponseSurfaceFixtures} 外壳类带 {@code @RestController}、但<b>自己不带任何方法映射</b>，
 * 它只为守卫的"扫描确实能找到夹具根里的类"这条断言提供靶子——一个没有映射的 {@code @RestController}
 * 只是个没人调用的 bean，与 {@link GuardFixtures} 现状同形。
 * 而下面每个形状夹具（以及 {@code ShapedNested} 里那七个组件靶 record）<b>一律不带任何 bean
 * stereotype</b>（没有 {@code @RestController}），映射注解只挂在方法上。因为 Spring 的
 * {@code RequestMappingHandlerMapping#isHandler} 判的是
 * <b>类上</b>有没有 {@code @Controller}／{@code @RequestMapping}：类上没有 stereotype 就不会被组件扫描
 * 收成 bean，方法上的 {@code @GetMapping} 也就永远不会注册成真路由。这些类因此只作为
 * "直接喂给判定函数的形状"存在，不进容器、不出路由、不出现在 OpenAPI 文档里。
 * 反过来，如果给它们补上 {@code @RestController}，它们就会在每一个 {@code @SpringBootTest}
 * 起的完整容器里注册出五条真端点——那才是污染。
 *
 * <p>public 与 static 是反射可见性要求，不是设计意图，请勿照此写生产 controller。
 */
@RestController
public class ResponseSurfaceFixtures {

    /**
     * 反例：不受控键集合。
     *
     * <p>两个方法分别守两件事。{@code leakMap} 是规格点名的主形状。{@code leakTypedMap} 守的是
     * "Map 不剥值类型"这条判据<b>本身</b>：只放 {@code Map<String,Object>} 时，剥与不剥都红
     * （剥出来的 {@code Object} 也违规），看不出差别；换成值类型本身合法的 {@code Map<String,String>}，
     * 剥掉就会变成绿——这条突变只有配了这个夹具才打得着。
     */
    public static class ShapedMap {
        @GetMapping("/__guard_fixture__/leak-map")
        public Map<String, Object> leakMap() {
            return null;
        }

        @PostMapping("/__guard_fixture__/leak-typed-map")
        public Map<String, String> leakTypedMap() {
            return null;
        }
    }

    /**
     * 反例：载荷"是个类型"但对外说不出任何键集合。
     *
     * <p>{@code leakWrappedText} 比 {@code leakText} 多守一步：它证明"剥 {@code ResponseEntity}"真的
     * 执行了。只放裸 {@code String}，那么"包装整个不剥"的突变会因为 {@code ResponseEntity} 不在白名单
     * 而照样报违规，看不出剥没剥；带包装的那个才会把这条突变暴露出来。ranking 两个读接口与推荐位
     * 管理四条端点今天的病灶就是这个形状。
     */
    public static class ShapedScalar {
        @GetMapping("/__guard_fixture__/leak-text")
        public String leakText() {
            return null;
        }

        @PutMapping("/__guard_fixture__/leak-wrapped-text")
        public ResponseEntity<String> leakWrappedText() {
            return null;
        }
    }

    /**
     * 反例：凭据实体与领域对象／枚举出现在载荷。
     *
     * <p>{@code leakEnum} 是 §4.3 的突变靶（把 {@code TaskView.priority} 改成领域枚举）；
     * {@code leakTask} 与 {@code leakEntity} 分别打"视图与领域没分开"与"凭据泄漏"两条不同的病灶，
     * 它们同为禁用清单成员但报错必须说不同的事，所以分在同一个类里由三条端点各自承载。
     */
    public static class ShapedDomain {
        @GetMapping("/__guard_fixture__/leak-entity")
        public UserAccount leakEntity() {
            return null;
        }

        @PostMapping("/__guard_fixture__/leak-task")
        public Task leakTask() {
            return null;
        }

        @DeleteMapping("/__guard_fixture__/leak-enum")
        public TaskPriority leakEnum() {
            return null;
        }
    }

    /**
     * 反例：解析不出确定载荷类型。
     *
     * <p>守 {@code effectivePayload} 最后那条兜底行。裸类型在反射里是 {@code Class} 而不是
     * {@code ParameterizedType}，走不到这一分支，只有通配符能守住它——auth 侧的
     * {@link GuardFixtures.ShapedRaw} 类注记录过这条实测（把该行改成别的返回值，全仓照样全绿）。
     */
    public static class ShapedUnresolvable {
        @GetMapping("/__guard_fixture__/leak-wildcard")
        public ResponseEntity<?> leakWildcard() {
            return null;
        }

        /** {@code @ExceptionHandler} 也要能被脱选：advice 的五条违规走的是这条路而不是映射那条。 */
        @ExceptionHandler(IllegalStateException.class)
        public ResponseEntity<String> leakHandledScalar() {
            return null;
        }
    }

    /**
     * 反例族：<b>顶层载荷已白名单，组件里夹带不该出去的东西</b>。
     *
     * <p>这一族是 §4.3 逼出来的，不是补全症。原文的突变实验（tasks 4.3）把
     * {@code TaskView.priority} 从 {@code String} 改成 {@code TaskPriority}，取值域断言与守卫
     * <b>两条都不红</b>——因为判定只看 {@code effectivePayload} 折出来的最外层类型，
     * {@code TaskView} 本身在白名单里。守卫当时是全绿的，而它的正主已经被违反。按原文
     * "若两条都不红……回来修判据而不是放过"，判定加了组件层递归，这六个 record 就是那一步的靶：
     * 每个 record 各守组件层的一条分支，缺一条那条分支就退回无人验证的状态。
     *
     * <p>六个 record 分别打：{@link SmuggledEnum} 领域枚举（§4.3 的原始突变）、
     * {@link SmuggledMap} 键集合不受控、{@link SmuggledObject} 结构化载荷里嵌无结构洞、
     * {@link SmuggledOuter}＋{@link SmuggledInner} <b>两</b>层递归（只递归一层就检不出它）、
     * {@link SmuggledForeign} 跨域借用别的域的具名 DTO（顶层已按包白名单，组件层同样要按包）、
     * {@link SmuggledArray} 数组组件的解包（不解包会读成 {@code Object}，报错方向错）。
     *
     * <p>{@code smuggledMap} 特意套一层 {@code ResponseEntity}：它同时证明"剥包装"与"剥完之后
     * 还要递归"两件事真的都执行了。
     */
    public static class ShapedNested {
        @GetMapping("/__guard_fixture__/smuggle-enum")
        public SmuggledEnum smuggledEnum() {
            return null;
        }

        @GetMapping("/__guard_fixture__/smuggle-map")
        public ResponseEntity<SmuggledMap> smuggledMap() {
            return null;
        }

        @GetMapping("/__guard_fixture__/smuggle-object")
        public SmuggledObject smuggledObject() {
            return null;
        }

        @GetMapping("/__guard_fixture__/smuggle-deep")
        public SmuggledOuter smuggledDeep() {
            return null;
        }

        @GetMapping("/__guard_fixture__/smuggle-foreign")
        public SmuggledForeign smuggledForeign() {
            return null;
        }

        @GetMapping("/__guard_fixture__/smuggle-array")
        public SmuggledArray smuggledArray() {
            return null;
        }
    }

    /** 组件层靶：领域枚举。§4.3 原始突变的最小复现——顶层完全合规，病灶在第二个组件。 */
    public record SmuggledEnum(String title, TaskPriority priority) {
    }

    /** 组件层靶：{@code Map} 组件。它的病灶是键集合不受控，与整载荷是 {@code Map} 同罪不同形。 */
    public record SmuggledMap(String title, Map<String, Object> extra) {
    }

    /** 组件层靶：{@code Object} 组件。注意 {@code String} 组件不判红，见 {@link LegitNested}。 */
    public record SmuggledObject(String title, Object blob) {
    }

    /** 组件层靶：嵌套两层的第一个 record——只递归一层的话红的是 {@code SmuggledInner} 而不是 {@code Task}。 */
    public record SmuggledOuter(String title, SmuggledInner inner) {
    }

    /** 组件层靶：嵌套两层的第二个 record，真病灶 {@code Task} 藏在这里面。 */
    public record SmuggledInner(Task task) {
    }

    /**
     * 组件层靶：借<b>别的域</b>的具名 DTO 当组件。
     *
     * <p>{@code AssistantReply} 是 ai 域的白名单成员，拿它当夹具域的组件就是"借一个现成的合规类型
     * 把不属于自己的承诺说出口"——与顶层跨域借用是同一条病，所以组件层必须用<b>同一份</b>按包清单，
     * 而不是一个全局的"曾经合规过"集合。
     */
    public record SmuggledForeign(String title, AssistantReply borrowed) {
    }

    /** 组件层靶：数组组件。 {@code getRecordComponents()} 给的是 {@code TaskPriority[]}，要解到元素。 */
    public record SmuggledArray(String title, TaskPriority[] prios) {
    }

    /**
     * 正例（组件层）：合规的嵌套形状。
     *
     * <p>它单独存在是为了卡住一个过头的修法——组件层照抄顶层的 {@code SCALAR} 口径会让
     * {@code List<String> tags} 判红，§4 刚转绿的 task 域当场退回红灯（{@code TaskView} 就有这个组件）。
     * 同时 {@code inner} 守"合法的内嵌视图要能递归进去且不误伤"：{@code HelloResponse} 的组件是
     * {@code String}，两层都必须是绿。
     */
    public static class ShapedNestedGood {
        @GetMapping("/__guard_fixture__/ok-nested")
        public LegitNested okNested() {
            return null;
        }
    }

    /** 组件层正例：{@code String} 叶子、内嵌白名单视图、容器解包，三条都必须放行。 */
    public record LegitNested(String title, List<String> tags, HelloResponse inner) {
    }

    /**
     * 正例：白名单出参与两种无体响应。
     *
     * <p>证明判定不是恒红。{@code ResponseEntity<Void>} 与 {@code void} 分别守两条无体路径：本变更要改的
     * {@code RecommendAdminController#delete} 与 {@code TaskController#delete} 是前者，auth 的一批
     * 204 端点是后者。少一条，"把 {@code Void} 误判成违规"或"把 {@code void} 误判成违规"的突变就有
     * 一条打得不着。
     */
    public static class ShapedSurfaceGood {
        @GetMapping("/__guard_fixture__/ok-hello")
        public HelloResponse hello() {
            return null;
        }

        @GetMapping("/__guard_fixture__/ok-user")
        public AuthDtos.UserPublic user() {
            return null;
        }

        @DeleteMapping("/__guard_fixture__/no-body")
        public ResponseEntity<Void> noBody() {
            return null;
        }

        @PostMapping("/__guard_fixture__/no-content")
        public void noContent() {
        }
    }
}
