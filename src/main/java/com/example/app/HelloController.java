package com.example.app;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 骨架演示接口（demo-api spec）：供前端联调与前后端链路探活。
 * 刻意不放进 task 包——它的错误响应不受 {@link com.example.app.task.TaskApiAdvice} 影响。
 */
@RestController
@RequestMapping("/api")
public class HelloController {

    /** GET /api/hello：返回 {message: 非空字符串}，无业务语义，永远成功。 */
    @GetMapping("/hello")
    public HelloResponse hello() {
        return new HelloResponse("Hello from Spring Boot 4.2 backend");
    }
}
