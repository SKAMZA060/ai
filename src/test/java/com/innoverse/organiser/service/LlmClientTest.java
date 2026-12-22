package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Unit tests for the DeepSeek request/response contract; live call is key-gated. */
class LlmClientTest {

	@Test
	void buildsChatCompletionRequest() {
		LlmClient client = new LlmClient("test-key", "deepseek-flash");

		String body = client.buildRequestBody("system prompt", "user prompt");
		JsonNode root = new ObjectMapper().readTree(body);

		assertEquals("deepseek-flash", root.path("model").asString());
		assertEquals("system", root.path("messages").path(0).path("role").asString());
		assertEquals("system prompt", root.path("messages").path(0).path("content").asString());
		assertEquals("user", root.path("messages").path(1).path("role").asString());
		assertEquals("user prompt", root.path("messages").path(1).path("content").asString());
		assertEquals("json_object", root.path("response_format").path("type").asString());
		assertEquals("disabled", root.path("thinking").path("type").asString());
	}

	@Test
	void extractsAssistantContent() {
		String response = """
				{"choices":[{"message":{"role":"assistant","content":"{\\"summary\\":\\"Hi\\"}"}}]}
				""";

		assertEquals("{\"summary\":\"Hi\"}", LlmClient.extractContent(response));
	}

	@Test
	void rejectsEmptyContent() {
		assertThrows(LlmClient.LlmException.class,
				() -> LlmClient.extractContent("{\"choices\":[{\"message\":{\"content\":\"\"}}]}"));
	}

	@Test
	@Tag("eval")
	void liveDeepSeekHello() {
		String key = System.getenv("DEEPSEEK_API_KEY");
		assumeTrue(key != null && !key.isBlank(), "Set DEEPSEEK_API_KEY to run the live DeepSeek test.");

		LlmClient client = new LlmClient(key, System.getenv().getOrDefault("DEEPSEEK_MODEL", "deepseek-flash"));
		String reply = client.complete(
				"You are a concise assistant. Return a JSON object.",
				"Return {\"message\":\"hello\"}.");

		assertFalse(reply.isBlank(), "Expected a non-empty reply from DeepSeek");
		System.out.println("DeepSeek says: " + reply);
	}
}
