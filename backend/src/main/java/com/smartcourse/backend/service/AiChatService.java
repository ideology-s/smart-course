package com.smartcourse.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.BusinessException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AiChatService {

    private final DifyGatewayService difyGatewayService;

    @Value("${ai.api-key:}")
    private String apiKey;

    @Value("${ai.model:Pro/moonshotai/Kimi-K2.6}")
    private String model;

    @Value("${ai.base-url:https://api.siliconflow.cn/v1}")
    private String baseUrl;

    @Value("${dify.api-key:}")
    private String difyApiKey;

    @Value("${dify.base-url:http://localhost/v1}")
    private String difyBaseUrl;

    @Value("${dify.knowledge-graph-workflow-key:}")
    private String difyKnowledgeGraphWorkflowKey;

    @Value("${dify.course-catalog-workflow-key:}")
    private String difyCourseCatalogWorkflowKey;

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    public AiChatService(DifyGatewayService difyGatewayService) {
        this.difyGatewayService = difyGatewayService;
    }

    private static final String SYSTEM_PROMPT = """
            你是"文枢"智慧课程平台的 AI 学习助理。你的职责是：
            1. 帮助学生解答课程学习中的问题
            2. 分析学生的学习情况并给出建议
            3. 推荐合适的学习资源
            4. 帮助学生复习和巩固知识点
            
            请用友好、耐心的语气回答问题，适当使用 Markdown 格式（如加粗、列表、代码块）让回答更清晰。
            回答要简洁明了，避免过长的回复。
            """;

    private static final String KNOWLEDGE_GRAPH_SYSTEM_PROMPT = """
            你是课程知识图谱助手。请根据课程主题，输出 JSON 格式的知识图谱，
            只输出 JSON，不要任何额外说明。结构：
            {"nodes":[{"name","code","description","difficulty","level","parentCode"}],
             "edges":[{"sourceCode","targetCode","relationType","weight"}]}
            difficulty 限:入门|基础|进阶|综合；relationType 限:CONTAINS|PREREQUISITE|RELATED。
            """;

    private static final String COURSE_CATALOG_SYSTEM_PROMPT = """
            你是课程目录识别助手。请根据课程大纲文本提取课程目录结构，
            只输出 JSON，不要任何额外说明。
            JSON 结构必须为：
            {"nodes":[{"title":"第1章 xxx","nodeType":"章","code":"1","parentCode":null,"knowledgePoints":["知识点1"]}]}
            规则：
            1. nodeType 只允许：章、节。
            2. 章节点的 parentCode 必须为 null；节节点的 parentCode 必须指向所属章 code。
            3. code 必须唯一；章使用 1、2、3...；节使用 1.1、1.2、2.1...。
            4. knowledgePoints 输出该章节涉及的 0-5 个核心知识点数组。
            5. title 保持适合直接作为课程目录展示的中文标题。
            """;

    public String chat(String userMessage, String context) {
        if (difyApiKey != null && !difyApiKey.isBlank()) {
            return difyGatewayService.chat(difyBaseUrl, difyApiKey, buildSystemPrompt(context), userMessage);
        }

        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(500, "AI 服务未配置 API Key");
        }

        try {
            return requestCompletion(buildSystemPrompt(context), userMessage, 0.7);
        } catch (IOException e) {
            throw new BusinessException(500, "AI 服务连接失败: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(500, "AI 服务请求被中断");
        }
    }

    public String generateKnowledgeGraphDraft(String context) {
        if (difyKnowledgeGraphWorkflowKey != null && !difyKnowledgeGraphWorkflowKey.isBlank()) {
            return difyGatewayService.runWorkflow(
                    difyBaseUrl,
                    difyKnowledgeGraphWorkflowKey,
                    Map.of(
                            "system_prompt", KNOWLEDGE_GRAPH_SYSTEM_PROMPT,
                            "course_context", context
                    )
            );
        }

        if (difyApiKey != null && !difyApiKey.isBlank()) {
            return difyGatewayService.chat(difyBaseUrl, difyApiKey, KNOWLEDGE_GRAPH_SYSTEM_PROMPT, context);
        }

        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(500, "AI 服务未配置 API Key");
        }

        try {
            return requestCompletion(KNOWLEDGE_GRAPH_SYSTEM_PROMPT, context, 0.5, 2000, Duration.ofSeconds(90));
        } catch (IOException e) {
            throw new BusinessException(500, "AI 服务连接失败: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(500, "AI 服务请求被中断");
        }
    }

    public String generateCourseCatalogDraft(String context) {
        if (difyCourseCatalogWorkflowKey != null && !difyCourseCatalogWorkflowKey.isBlank()) {
            return difyGatewayService.runWorkflow(
                    difyBaseUrl,
                    difyCourseCatalogWorkflowKey,
                    Map.of(
                            "system_prompt", COURSE_CATALOG_SYSTEM_PROMPT,
                            "catalog_context", context
                    )
            );
        }

        if (difyApiKey != null && !difyApiKey.isBlank()) {
            return difyGatewayService.chat(difyBaseUrl, difyApiKey, COURSE_CATALOG_SYSTEM_PROMPT, context);
        }

        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(500, "AI 服务未配置 API Key");
        }

        try {
            return requestCompletion(COURSE_CATALOG_SYSTEM_PROMPT, context, 0.3, 2000, Duration.ofSeconds(90));
        } catch (IOException e) {
            throw new BusinessException(500, "AI 服务连接失败: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(500, "AI 服务请求被中断");
        }
    }

    public void chatStream(String userMessage, String context, Consumer<String> onChunk) {
        if (difyApiKey != null && !difyApiKey.isBlank()) {
            onChunk.accept(difyGatewayService.chat(difyBaseUrl, difyApiKey, buildSystemPrompt(context), userMessage));
            return;
        }

        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(500, "AI 服务未配置 API Key");
        }

        try {
            String systemPrompt = buildSystemPrompt(context);
            Map<String, Object> body = Map.of(
                    "model", model,
                    "messages", List.of(
                            Map.of("role", "system", "content", systemPrompt),
                            Map.of("role", "user", "content", userMessage)
                    ),
                    "temperature", 0.7,
                    "max_tokens", 2048,
                    "stream", true
            );

            String jsonBody = MAPPER.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .timeout(Duration.ofSeconds(60))
                    .build();

            HttpResponse<java.io.InputStream> response = HTTP_CLIENT.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());

            if (response.statusCode() != 200) {
                throw new BusinessException(500, "AI 服务请求失败: HTTP " + response.statusCode());
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("data:")) {
                        handleStreamLine(trimmed, onChunk);
                    }
                }
            }
        } catch (IOException e) {
            throw new BusinessException(500, "AI 服务连接失败: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(500, "AI 服务请求被中断");
        }
    }

    private void handleStreamLine(String line, Consumer<String> onChunk) {
        String data = line.substring("data:".length()).trim();
        if (data.isEmpty() || "[DONE]".equals(data)) {
            return;
        }

        try {
            JsonNode root = MAPPER.readTree(data);
            JsonNode choices = root.get("choices");
            if (choices == null || choices.isEmpty()) {
                return;
            }
            JsonNode content = choices.get(0).path("delta").path("content");
            if (!content.isMissingNode() && !content.isNull()) {
                onChunk.accept(content.asText());
            }
        } catch (IOException e) {
            throw new BusinessException(500, "AI 流式响应解析失败");
        }
    }

    private String buildSystemPrompt(String context) {
        StringBuilder prompt = new StringBuilder(SYSTEM_PROMPT);
        if (context != null && !context.isBlank()) {
            prompt.append("\n\n以下是我为你提供的学生相关上下文信息，请在回答时参考这些信息：\n");
            prompt.append(context);
        }
        return prompt.toString();
    }

    private String requestCompletion(String systemPrompt, String userPrompt, double temperature)
            throws IOException, InterruptedException {
        return requestCompletion(systemPrompt, userPrompt, temperature, 2048, Duration.ofSeconds(60));
    }

    private String requestCompletion(String systemPrompt, String userPrompt, double temperature, int maxTokens, Duration timeout)
            throws IOException, InterruptedException {
        Map<String, Object> body = Map.of(
                "model", model,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                ),
                "temperature", temperature,
                "max_tokens", maxTokens
        );

        String jsonBody = MAPPER.writeValueAsString(body);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .timeout(timeout)
                .build();

        HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new BusinessException(500, "AI 服务请求失败: HTTP " + response.statusCode());
        }

        JsonNode root = MAPPER.readTree(response.body());
        JsonNode choices = root.get("choices");
        if (choices == null || choices.isEmpty()) {
            throw new BusinessException(500, "AI 服务返回为空");
        }

        return choices.get(0).get("message").get("content").asText();
    }
}
