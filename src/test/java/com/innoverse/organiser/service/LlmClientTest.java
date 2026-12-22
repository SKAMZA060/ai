package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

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
		String key = configuredApiKey();
		assumeTrue(key != null && !key.isBlank(),
				"Set deepseek.api.key in local application.properties (or DEEPSEEK_API_KEY) to run the live test.");

		LlmClient client = new LlmClient(key, System.getenv().getOrDefault("DEEPSEEK_MODEL", "deepseek-flash"));
		String reply = client.complete(
				"You are a concise assistant. Return a JSON object.",
				"Return {\"message\":\"hello\"}.");

		assertFalse(reply.isBlank(), "Expected a non-empty reply from DeepSeek");
		System.out.println("DeepSeek says: " + reply);
	}

	/**
	 * Resolves the key the same way the app does: environment variable first, then the
	 * local gitignored application.properties file on the test classpath.
	 */
	private static String configuredApiKey() {
		String envKey = System.getenv("DEEPSEEK_API_KEY");
		if (envKey != null && !envKey.isBlank()) {
			return envKey;
		}
		try (InputStream input = LlmClientTest.class.getClassLoader()
				.getResourceAsStream("application.properties")) {
			if (input != null) {
				Properties properties = new Properties();
				properties.load(input);
				String value = properties.getProperty("deepseek.api.key");
				if (value != null && !value.isBlank() && !value.startsWith("${")) {
					return value;
				}
			}
		} catch (IOException ignored) {
			// fall through and let the assumption skip the live test
		}
		return null;
	}
}
