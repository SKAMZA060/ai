package com.innoverse.organiser.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Client for OpenAI's Audio Transcriptions endpoint.
 *
 * <p>Audio recordings are sent as multipart/form-data with the configured
 * transcription model; OpenAI returns JSON containing the transcript text.
 * This is separate from {@link LlmClient}: DeepSeek handles text extraction,
 * while OpenAI is used only when the user uploads an audio recording.
 */
@Component
public class OpenAiTranscriptionClient {

	static final String DEFAULT_API_URL = "https://api.openai.com/v1/audio/transcriptions";
	static final String DEFAULT_MODEL = "gpt-transcribe";
	static final int MAX_AUDIO_BYTES = 25 * 1024 * 1024;

	private final String apiKey;
	private final String model;
	private final String apiUrl;
	private final HttpClient httpClient;
	private final ObjectMapper objectMapper = new ObjectMapper();

	public OpenAiTranscriptionClient(
			@Value("${OPENAI_API_KEY:${openai.api.key:}}") String apiKey,
			@Value("${OPENAI_TRANSCRIPTION_MODEL:${openai.transcription.model:gpt-transcribe}}") String model,
			@Value("${OPENAI_API_URL:https://api.openai.com/v1/audio/transcriptions}") String apiUrl) {
		this.apiKey = apiKey;
		this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model;
		this.apiUrl = apiUrl == null || apiUrl.isBlank() ? DEFAULT_API_URL : apiUrl;
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.build();
	}

	/**
	 * Uploads audio bytes to OpenAI and returns the transcription text.
	 *
	 * @throws TranscriptionException when the key is missing, the file is empty or
	 *                                too large, the API fails, or the response has no text
	 */
	public String transcribe(byte[] audio, String filename, String contentType) {
		if (apiKey == null || apiKey.isBlank()) {
			throw new TranscriptionException("OPENAI_API_KEY is not set.");
		}
		if (audio == null || audio.length == 0) {
			throw new TranscriptionException("Audio file is empty.");
		}
		if (audio.length > MAX_AUDIO_BYTES) {
			throw new TranscriptionException("Audio file is too large (max 25 MB).");
		}

		String boundary = "----OrganiserBoundary" + UUID.randomUUID().toString().replace("-", "");
		byte[] body = buildMultipartBody(audio, filename, contentType, boundary);

		HttpRequest request = HttpRequest.newBuilder(URI.create(apiUrl))
				.timeout(Duration.ofSeconds(120))
				.header("Authorization", "Bearer " + apiKey)
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.POST(HttpRequest.BodyPublishers.ofByteArray(body))
				.build();

		try {
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				throw new TranscriptionException("OpenAI transcription returned HTTP " + response.statusCode() + ".");
			}
			return extractText(response.body());
		} catch (IOException e) {
			throw new TranscriptionException("Could not reach the OpenAI transcription API: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new TranscriptionException("OpenAI transcription call was interrupted.", e);
		}
	}

	byte[] buildMultipartBody(byte[] audio, String filename, String contentType, String boundary) {
		String safeFilename = sanitizeFilename(filename);
		String safeContentType = normalizeContentType(contentType);

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
		out.writeBytes(("Content-Disposition: form-data; name=\"file\"; filename=\""
				+ safeFilename + "\"\r\n").getBytes(StandardCharsets.UTF_8));
		out.writeBytes(("Content-Type: " + safeContentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		out.writeBytes(audio);
		out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		out.writeBytes(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
		out.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n".getBytes(StandardCharsets.UTF_8));
		out.writeBytes(model.getBytes(StandardCharsets.UTF_8));
		out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
		out.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return out.toByteArray();
	}

	static String extractText(String responseBody) {
		try {
			JsonNode root = new ObjectMapper().readTree(responseBody);
			JsonNode text = root.path("text");
			if (!text.isString() || text.asString().isBlank()) {
				throw new TranscriptionException("OpenAI transcription returned no text.");
			}
			return text.asString().trim();
		} catch (JacksonException e) {
			throw new TranscriptionException("OpenAI transcription returned malformed JSON.", e);
		}
	}

	static String sanitizeFilename(String filename) {
		if (filename == null || filename.isBlank()) {
			return "audio";
		}
		String cleaned = filename.replaceAll("[^A-Za-z0-9._-]", "_");
		return cleaned.isBlank() ? "audio" : cleaned;
	}

	static String normalizeContentType(String contentType) {
		if (contentType == null || contentType.isBlank()) {
			return "application/octet-stream";
		}
		String normalized = contentType.trim().toLowerCase(Locale.ROOT);
		if (normalized.contains("\r") || normalized.contains("\n")) {
			return "application/octet-stream";
		}
		return normalized;
	}

	/** Unchecked failure from the audio transcription integration. */
	public static class TranscriptionException extends RuntimeException {

		public TranscriptionException(String message) {
			super(message);
		}

		public TranscriptionException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
