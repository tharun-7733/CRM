package com.cortexcrm.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * OpenAI-compatible LLM client (configured for OpenRouter by default).
 */
@Component
@RequiredArgsConstructor
public class AiClient {

    private static final Logger log = LoggerFactory.getLogger(AiClient.class);
    private static final String DEFAULT_BASE_URL = "https://openrouter.ai/api/v1";
    private static final String DEFAULT_MODEL = "openai/gpt-4o-mini";

    private final AiProperties props;
    private RestClient client;

    private RestClient http() {
        if (client == null) {
            String baseUrl = (props.baseUrl() != null && !props.baseUrl().isBlank())
                    ? props.baseUrl()
                    : DEFAULT_BASE_URL;
            client = RestClient.builder()
                    .baseUrl(baseUrl)
                    .defaultHeader("Authorization", "Bearer " + props.key())
                    .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .defaultHeader("HTTP-Referer", "http://localhost:5173")
                    .defaultHeader("X-Title", "CortexCRM")
                    .build();
        }
        return client;
    }

    public String complete(String systemPrompt, List<Message> messages, int maxTokens) {
        if (props.key() == null || props.key().isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "OpenRouter API key not configured (set OPENROUTER_API_KEY env var)");
        }

        String model = (props.model() != null && !props.model().isBlank())
                ? props.model()
                : DEFAULT_MODEL;

        List<Map<String, String>> chatMessages = new ArrayList<>(messages.size() + 1);
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            chatMessages.add(Map.of("role", "system", "content", systemPrompt));
        }
        for (Message m : messages) {
            chatMessages.add(Map.of("role", m.role(), "content", m.content()));
        }

        Map<String, Object> body = Map.of(
                "model", model,
                "max_tokens", maxTokens,
                "messages", chatMessages
        );

        long start = System.currentTimeMillis();
        try {
            ChatCompletionResponse response = http().post()
                    .uri("/chat/completions")
                    .body(body)
                    .retrieve()
                    .body(ChatCompletionResponse.class);

            long elapsed = System.currentTimeMillis() - start;
            if (response == null || response.choices == null || response.choices.isEmpty()
                    || response.choices.get(0).message == null
                    || response.choices.get(0).message.content == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Empty response from AI provider");
            }
            String text = response.choices.get(0).message.content;
            if (response.usage != null) {
                log.info("[AI] model={} {}ms in={} out={}",
                        model, elapsed, response.usage.prompt_tokens, response.usage.completion_tokens);
            }
            return text;
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RestClientResponseException e) {
            log.error("AI API call failed ({}): {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "AI provider error (" + e.getStatusCode().value() + "): " + e.getStatusText());
        } catch (Exception e) {
            log.error("AI API call failed", e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI provider error: " + e.getMessage());
        }
    }

    public record Message(String role, String content) {
        public static Message user(String text) { return new Message("user", text); }
        public static Message assistant(String text) { return new Message("assistant", text); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class ChatCompletionResponse {
        public List<Choice> choices;
        public Usage usage;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Choice {
        public ChoiceMessage message;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class ChoiceMessage {
        public String role;
        public String content;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    static class Usage {
        public int prompt_tokens;
        public int completion_tokens;
    }
}
