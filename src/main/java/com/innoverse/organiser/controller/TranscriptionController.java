package com.innoverse.organiser.controller;

import java.io.IOException;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.innoverse.organiser.service.OpenAiTranscriptionClient;

/**
 * Accepts uploaded audio recordings and returns their transcript text.
 *
 * <p>The extracted transcript is returned to the browser, which places it in the
 * note box before the normal note-extraction flow runs.
 */
@RestController
public class TranscriptionController {

	private final OpenAiTranscriptionClient client;

	public TranscriptionController(OpenAiTranscriptionClient client) {
		this.client = client;
	}

	@PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<?> transcribe(
			@RequestParam(value = "file", required = false) MultipartFile file) {
		if (file == null || file.isEmpty()) {
			return ResponseEntity.badRequest().body(Map.of("error", "Audio file is required."));
		}

		try {
			String text = client.transcribe(
					file.getBytes(), file.getOriginalFilename(), file.getContentType());
			return ResponseEntity.ok(Map.of("text", text));
		} catch (IOException e) {
			return ResponseEntity.badRequest()
					.body(Map.of("error", "Could not read the uploaded audio file."));
		} catch (OpenAiTranscriptionClient.TranscriptionException e) {
			return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
					.body(Map.of("error", e.getMessage()));
		}
	}
}
