package com.example.app.ai;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 助手探活接口，change: add-spring-ai：链路验证而非业务功能。
 * 独立于 task 包，不受 TaskApiAdvice 影响；503（未启用）/200（模型应答）/404（路径不存在）三态可区分。
 *
 * <p>change: add-typed-controller-responses §3.2：出参由 {@code ResponseEntity<Map<String,String>>}
 * 改为 {@link AssistantReply}，未启用改抛 {@link AssistantDisabledException} 交
 * {@link AssistantApiAdvice} 映射 503。<b>线上形状不变</b>（200 → {@code {reply}}、503 →
 * {@code {error}}），改的是"这个形状由哪个编译期产物担保"。原先 {@code ResponseEntity} 只为 503
 * 而存在，成功分支的 200 是它的默认值；现在状态码归 advice，控制器只剩成功形状，返回类型恰好就是
 * 它对外承诺的成功体（design D-2 取这一方案的完整理由，含被否掉的 sealed interface 路线）。
 */
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AssistantService service;

    public AssistantController(AssistantService service) {
        this.service = service;
    }

    /** GET /api/assistant/ping：启用时 200 + {reply}，未启用时 503 + {error:"助手未启用"}。 */
    @GetMapping("/ping")
    public AssistantReply ping() {
        return service.ping()
                .map(AssistantReply::new)
                .orElseThrow(AssistantDisabledException::new);
    }
}
