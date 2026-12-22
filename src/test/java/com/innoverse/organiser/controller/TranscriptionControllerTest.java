package com.innoverse.organiser.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import com.innoverse.organiser.service.OpenAiTranscriptionClient;

class TranscriptionControllerTest {

	@Test
	void rejectsEmptyUpload() {
		TranscriptionController controller = new TranscriptionController(mock(OpenAiTranscriptionClient.class));

		ResponseEntity<?> response = controller.transcribe(
				new MockMultipartFile("file", "empty.mp3", "audio/mpeg", new byte[0]));

		assertEquals(400, response.getStatusCode().value());
		assertEquals("Audio file is required.", ((Map<?, ?>) response.getBody()).get("error"));
	}

	@Test
	void returnsTranscriptText() {
		OpenAiTranscriptionClient client = mock(OpenAiTranscriptionClient.class);
		when(client.transcribe(any(byte[].class), anyString(), anyString())).thenReturn("hello from audio");
		TranscriptionController controller = new TranscriptionController(client);

		ResponseEntity<?> response = controller.transcribe(
				new MockMultipartFile("file", "meeting.m4a", "audio/mp4", "audio".getBytes()));

		assertEquals(200, response.getStatusCode().value());
		assertEquals("hello from audio", ((Map<?, ?>) response.getBody()).get("text"));
	}
}
