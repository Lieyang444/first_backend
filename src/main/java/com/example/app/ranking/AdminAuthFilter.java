package com.example.app.ranking;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * add-homepage-data-aggregation（D-6）：/api/admin/* 的 X-Admin-Token 门禁。
 * fail-closed 双语义：期望 token 未配置（空）→ 一切请求 401（宁拒勿放，spec 场景
 * 「未配置 token 时 fail-closed」）；已配置→常时序比较防旁路。401 体只回稳定形状，
 * 不回显任何 token 线索。
 */
class AdminAuthFilter extends OncePerRequestFilter {

    private final String expectedToken;

    AdminAuthFilter(String expectedToken) {
        this.expectedToken = expectedToken;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String presented = request.getHeader("X-Admin-Token");
        if (expectedToken == null || expectedToken.isBlank() || presented == null
                || !MessageDigest.isEqual(expectedToken.getBytes(StandardCharsets.UTF_8),
                        presented.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"detail\":\"missing or invalid admin token\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
