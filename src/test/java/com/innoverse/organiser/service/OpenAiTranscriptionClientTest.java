package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/**
 * Deterministic tests for the OpenAI audio transcription request/response contract.
 * Uses a tiny local HTTP server so no API key or network call is required.
 */
class OpenAiTranscriptionClientTest {

	@Test
	void sendsMultipartRequestAndReturnsTranscriptText() throws Exception {
		AtomicReference<String> authorization = new AtomicReference<>();
		AtomicReference<String> contentType = new AtomicReference<>();
		AtomicReference<String> requestBody = new AtomicReference<>();

		HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/v1/audio/transcriptions", exchange -> {
			authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
			contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] response = "{\"text\":\"hello from audio\"}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, response.length);
			exchange.getResponseBody().write(response);
			exchange.close();
		});
		server.start();

		try {
			int port = server.getAddress().getPort();
			OpenAiTranscriptionClient client = new OpenAiTranscriptionClient(
					"test-key", "gpt-transcribe",
					"http://localhost:" + port + "/v1/audio/transcriptions");

			String text = client.transcribe(
					"fake-audio".getBytes(StandardCharsets.UTF_8),
					"meeting.m4a",
					"audio/mp4");

			assertEquals("hello from audio", text);
			assertEquals("Bearer test-key", authorization.get());
			assertTrue(contentType.get().startsWith("multipart/form-data; boundary="));
			String body = requestBody.get();
			assertTrue(body.contains("name=\"file\"; filename=\"meeting.m4a\""));
			assertTrue(body.contains("name=\"model\""));
			assertTrue(body.contains("gpt-transcribe"));
			assertTrue(body.contains("fake-audio"));
		} finally {
			server.stop(0);
		}
	}

	@Test
	void rejectsMissingKeyAndEmptyAudio() {
		OpenAiTranscriptionClient noKey = new OpenAiTranscriptionClient(
				"", "gpt-transcribe", "http://localhost:1/v1/audio/transcriptions");
		assertThrows(OpenAiTranscriptionClient.TranscriptionException.class,
				() -> noKey.transcribe("audio".getBytes(), "note.mp3", "audio/mpeg"));

		OpenAiTranscriptionClient client = new OpenAiTranscriptionClient(
				"key", "gpt-transcribe", "http://localhost:1/v1/audio/transcriptions");
		assertThrows(OpenAiTranscriptionClient.TranscriptionException.class,
				() -> client.transcribe(new byte[0], "note.mp3", "audio/mpeg"));
	}

	@Test
	void extractsTextAndRejectsEmptyText() {
		assertEquals("transcript", OpenAiTranscriptionClient.extractText("{\"text\":\"transcript\"}"));
		assertThrows(OpenAiTranscriptionClient.TranscriptionException.class,
				() -> OpenAiTranscriptionClient.extractText("{\"text\":\"\"}"));
	}
}
