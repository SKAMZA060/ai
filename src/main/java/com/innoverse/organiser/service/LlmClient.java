package com.innoverse.organiser.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Thin client for DeepSeek's OpenAI-compatible Chat Completions endpoint.
 *
 * <p>Responsibilities: build the request, attach the API key from configuration,
 * enforce timeouts, and extract the assistant's text. This client makes exactly one
 * HTTP attempt per call; retry policy belongs to {@code NoteService}. The API key is
 * never logged or placed in the request URL.
 *
 * <p>Configuration prefers Fly.io-style environment variables
 * ({@code DEEPSEEK_API_KEY}, {@code DEEPSEEK_MODEL}) and falls back to the local
 * gitignored {@code deepseek.api.key} / {@code deepseek.model} properties.
 */
@Component
public class LlmClient {

	static final String DEFAULT_API_URL = "https://api.deepseek.com/chat/completions";
	static final String DEFAULT_MODEL = "deepseek-flash";

	private final String apiKey;
	private final String model;
	private final HttpClient httpClient;
	private final ObjectMapper objectMapper = new ObjectMapper();

	public LlmClient(
			@Value("${DEEPSEEK_API_KEY:${deepseek.api.key:}}") String apiKey,
			@Value("${DEEPSEEK_MODEL:${deepseek.model:deepseek-flash}}") String model) {
		this.apiKey = apiKey;
		this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model;
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.build();
	}

	/**
	 * Sends a system/user message pair with JSON mode enabled.
	 *
	 * @return the raw assistant content (expected to be JSON; the caller parses and validates it)
	 * @throws LlmException if the key is missing, the network call fails, the response is
	 *                      non-2xx, or the response body is malformed/empty
	 */
	public String complete(String systemPrompt, String userPrompt) {
		if (apiKey == null || apiKey.isBlank()) {
			throw new LlmException("DEEPSEEK_API_KEY is not set.");
		}

		String requestBody = buildRequestBody(systemPrompt, userPrompt);
		HttpRequest request = HttpRequest.newBuilder(URI.create(DEFAULT_API_URL))
				.timeout(Duration.ofSeconds(60))
				.header("Content-Type", "application/json")
				.header("Authorization", "Bearer " + apiKey)
				.POST(HttpRequest.BodyPublishers.ofString(requestBody))
				.build();

		try {
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				throw new LlmException("DeepSeek API returned HTTP " + response.statusCode() + ".");
			}
			return extractContent(response.body());
		} catch (IOException e) {
			throw new LlmException("Could not reach the DeepSeek API: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new LlmException("DeepSeek API call was interrupted.", e);
		}
	}

	/**
	 * Builds the Chat Completions request body. Package-private so tests can inspect
	 * the contract without making a network call.
	 */
	String buildRequestBody(String systemPrompt, String userPrompt) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("model", model);
		body.put("messages", List.of(
				Map.of("role", "system", "content", systemPrompt),
				Map.of("role", "user", "content", userPrompt)));
		body.put("temperature", 0.2);
		body.put("thinking", Map.of("type", "disabled"));
		body.put("response_format", Map.of("type", "json_object"));
		body.put("stream", false);
		return objectMapper.writeValueAsString(body);
	}

	/**
	 * Extracts {@code choices[0].message.content} from a DeepSeek response.
	 * Package-private for direct unit testing.
	 */
	static String extractContent(String responseBody) {
		try {
			JsonNode root = new ObjectMapper().readTree(responseBody);
			JsonNode content = root.path("choices").path(0).path("message").path("content");
			if (!content.isString() || content.asString().isBlank()) {
				throw new LlmException("DeepSeek API returned an empty response.");
			}
			return content.asString();
		} catch (JacksonException e) {
			throw new LlmException("DeepSeek API returned malformed JSON.", e);
		}
	}

	/** Unchecked failure to obtain model output; caught by {@code NoteService}. */
	public static class LlmException extends RuntimeException {

		public LlmException(String message) {
			super(message);
		}

		public LlmException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
