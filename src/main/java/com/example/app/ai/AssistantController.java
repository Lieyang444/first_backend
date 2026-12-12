package com.example.app.ai;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 助手探活接口，change: add-spring-ai：链路验证而非业务功能。
 * 独立于 task 包，不受 TaskApiAdvice 影响；503（未启用）/200（模型应答）/404（路径不存在）三态可区分。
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
    public ResponseEntity<Map<String, String>> ping() {
        return service.ping()
                .map(reply -> ResponseEntity.ok(Map.of("reply", reply)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of("error", "助手未启用")));
    }
}
