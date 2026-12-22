package com.mini.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class GeminiHelloTest {

	static final String API_URL = "https://generativelanguage.googleapis.com/v1beta/interactions";
	static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
	static final String API_REVISION = "2026-05-20";

	@Test
	void extractsTextFromInteractionResponse() {
		String body = """
				{
				  "id": "test",
				  "status": "completed",
				  "steps": [
				    { "type": "thought", "signature": "abc" },
				    {
				      "type": "model_output",
				      "content": [
				        { "type": "text", "text": "Hello from the model." }
				      ]
				    }
				  ]
				}
				""";

		assertEquals("Hello from the model.", extractText(body));
	}

	@Test
	void helloLlm() throws Exception {
		String apiKey = System.getenv("GEMINI_API_KEY");
		assumeTrue(apiKey != null && !apiKey.isBlank(),
				"Set GEMINI_API_KEY to run the live Gemini hello test.");
		String model = System.getenv().getOrDefault("GEMINI_MODEL", DEFAULT_MODEL);

		ObjectMapper mapper = new ObjectMapper();
		String requestBody = mapper.writeValueAsString(Map.of(
				"model", model,
				"input", "Say hello to the AI Organiser project in one short sentence."));

		HttpRequest request = HttpRequest.newBuilder(URI.create(API_URL))
				.timeout(Duration.ofSeconds(30))
				.header("Content-Type", "application/json")
				.header("x-goog-api-key", apiKey)
				.header("Api-Revision", API_REVISION)
				.POST(HttpRequest.BodyPublishers.ofString(requestBody))
				.build();

		HttpResponse<String> response = HttpClient.newHttpClient()
				.send(request, HttpResponse.BodyHandlers.ofString());

		assertEquals(200, response.statusCode(),
				"Gemini returned HTTP " + response.statusCode() + ": " + response.body());

		String reply = extractText(response.body());
		System.out.println("Gemini says: " + reply);
		assertFalse(reply.isBlank(), "Expected a non-empty text reply from Gemini");
	}

	static String extractText(String responseBody) {
		JsonNode root = new ObjectMapper().readTree(responseBody);
		StringBuilder text = new StringBuilder();
		for (JsonNode step : root.path("steps")) {
			if ("model_output".equals(step.path("type").asString(""))) {
				for (JsonNode block : step.path("content")) {
					if ("text".equals(block.path("type").asString(""))) {
						text.append(block.path("text").asString(""));
					}
				}
			}
		}
		return text.toString();
	}

}
