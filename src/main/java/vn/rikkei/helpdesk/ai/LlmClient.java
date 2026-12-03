package vn.rikkei.helpdesk.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.helpdesk.common.BusinessException;

/** Client gọi API Chat Completions kiểu OpenAI với timeout, xử lý 429 và bảo mật khoá API. */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    private static final long MAX_RETRY_AFTER_MS = 3000L;
    private static final long DEFAULT_RETRY_AFTER_MS = 500L;

    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutSeconds;
    private final HttpClient httpClient;

    public LlmClient(
            ObjectMapper objectMapper,
            @Value("${llm.base-url}") String baseUrl,
            @Value("${llm.api-key:}") String apiKey,
            @Value("${llm.model}") String model,
            @Value("${llm.timeout-seconds:20}") int timeoutSeconds) {
        this.objectMapper = objectMapper;
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(this.timeoutSeconds))
                .build();
    }

    public String getModel() {
        return model;
    }

    /**
     * Gửi yêu cầu Chat Completions tới LLM.
     *
     * @return nội dung text tại choices[0].message.content, hoặc null nếu response 200 nhưng thiếu/hỏng cấu trúc.
     */
    public String chatCompletion(String systemPrompt, String userPrompt) {
        String payload = buildRequestBody(systemPrompt, userPrompt);
        HttpRequest request = buildHttpRequest(payload);

        HttpResponse<String> response = sendWithRetryOn429(request);
        if (response.statusCode() != 200) {
            log.warn("LLM trả mã HTTP {} từ endpoint chat/completions", response.statusCode());
            throw unavailable();
        }

        try {
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || contentNode.isNull() || !contentNode.isTextual()) {
                return null;
            }
            return contentNode.asText();
        } catch (JsonProcessingException ex) {
            log.warn("Không đọc được JSON phản hồi từ LLM: {}", ex.getOriginalMessage());
            return null;
        }
    }

    private HttpResponse<String> sendWithRetryOn429(HttpRequest request) {
        HttpResponse<String> response = execute(request);
        if (response.statusCode() == 429) {
            long waitMs = parseRetryAfterMs(response.headers().firstValue("Retry-After"));
            log.warn("LLM trả 429 (vượt hạn mức), chờ {} ms rồi thử lại 1 lần", waitMs);
            sleepQuietly(waitMs);
            response = execute(request);
        }
        return response;
    }

    private HttpResponse<String> execute(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException ex) {
            log.warn("Gọi LLM quá thời gian ({} giây)", timeoutSeconds);
            throw unavailable();
        } catch (IOException ex) {
            log.warn("Lỗi kết nối khi gọi LLM: {}", ex.getClass().getSimpleName());
            throw unavailable();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private HttpRequest buildHttpRequest(String payload) {
        try {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException ex) {
            log.warn("Cấu hình llm.base-url không hợp lệ");
            throw unavailable();
        }
    }

    private String buildRequestBody(String systemPrompt, String userPrompt) {
        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.2,
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)));
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw unavailable();
        }
    }

    private static long parseRetryAfterMs(Optional<String> headerValue) {
        if (headerValue.isEmpty()) {
            return DEFAULT_RETRY_AFTER_MS;
        }
        try {
            long seconds = Long.parseLong(headerValue.get().trim());
            if (seconds <= 0) {
                return 0L;
            }
            return Math.min(seconds * 1000L, MAX_RETRY_AFTER_MS);
        } catch (NumberFormatException ex) {
            return DEFAULT_RETRY_AFTER_MS;
        }
    }

    private static void sleepQuietly(long waitMs) {
        if (waitMs <= 0) {
            return;
        }
        try {
            Thread.sleep(waitMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private static String normalizeBaseUrl(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                "Dịch vụ AI tạm thời không phản hồi");
    }
}
