package com.example.app.ai;

import java.util.Optional;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * 助手探活服务，change: add-spring-ai。
 * 启用判据是 ChatModel bean 存在——仅当 spring.ai.model.*=openai 时由 provider 自动配置装配
 * （缺省全 none 不装配，见 TECH_SELECTION B6）。不能以 ChatClient.Builder 存在性判断：
 * 2.1 的 ChatClientAutoConfiguration 无条件注册 chatClientBuilder 且依赖 ChatModel，
 * 缺省态解析 Builder 会抛 UnsatisfiedDependencyException（实测 500 教训）。
 */
@Service
public class AssistantService {

    private final ObjectProvider<ChatModel> chatModels;

    private final ObjectProvider<ChatClient.Builder> builders;

    public AssistantService(ObjectProvider<ChatModel> chatModels, ObjectProvider<ChatClient.Builder> builders) {
        this.chatModels = chatModels;
        this.builders = builders;
    }

    /** 助手是否可用（provider 已装配 ChatModel）。 */
    public boolean isEnabled() {
        return chatModels.getIfAvailable() != null;
    }

    /** 以 "ping" 问模型，返回应答文本；未启用返回空。 */
    public Optional<String> ping() {
        if (chatModels.getIfAvailable() == null) {
            return Optional.empty();
        }
        return Optional.of(builders.getObject().build().prompt().user("ping").call().content());
    }
}
