package com.innoverse.organiser.service;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.LlmExtraction;
import com.innoverse.organiser.model.NoteRequest;
import com.innoverse.organiser.model.NoteResponse;
import com.innoverse.organiser.store.NoteStore;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class NoteService {

	static final int MAX_NOTE_LENGTH = 20_000;

	private final LlmClient llmClient;
	private final NoteStore noteStore;
	private final ObjectMapper objectMapper = new ObjectMapper();

	public NoteService(LlmClient llmClient, NoteStore noteStore) {
		this.llmClient = llmClient;
		this.noteStore = noteStore;
	}

	public List<NoteSummary> listNotes() {
		return noteStore.readAll().stream()
				.map(note -> new NoteSummary(
						note.id(),
						note.summary(),
						note.createdAt(),
						note.actionItems() == null ? 0 : note.actionItems().size()))
				.toList();
	}

	public Optional<NoteStore.StoredNote> findNote(String id) {
		return noteStore.find(id);
	}

	public NoteResponse process(NoteRequest request) {
		if (request == null || request.text() == null || request.text().isBlank()) {
			throw new IllegalArgumentException("Note text must not be blank.");
		}
		String noteText = request.text().trim();
		if (noteText.length() > MAX_NOTE_LENGTH) {
			throw new IllegalArgumentException(
					"Note text is too long (max " + MAX_NOTE_LENGTH + " characters).");
		}

		String noteId = UUID.randomUUID().toString();
		LocalDate today = LocalDate.now();
		try {
			LlmExtraction extraction = requestExtraction(noteText, today);
			NoteResponse response = buildResponse(noteId, extraction, noteText, today);
			noteStore.saveProcessed(noteText, response);
			return response;
		} catch (LlmClient.LlmException | InvalidExtractionException e) {
			noteStore.saveFailed(noteId, noteText, e.getMessage());
			throw new NoteProcessingException(noteId, e.getMessage(), e);
		}
	}

	private LlmExtraction requestExtraction(String noteText, LocalDate today) {
		String baseSystemPrompt = PromptTemplates.systemPrompt(today);
		String userPrompt = PromptTemplates.userPrompt(noteText);
		String rawResponse = llmClient.complete(baseSystemPrompt, userPrompt);
		try {
			return parseExtraction(rawResponse);
		} catch (InvalidExtractionException firstFailure) {
			String strictSystemPrompt = PromptTemplates.strictRetryPreamble() + "\n\n" + baseSystemPrompt;
			String retryResponse = llmClient.complete(strictSystemPrompt, userPrompt);
			return parseExtraction(retryResponse);
		}
	}

	LlmExtraction parseExtraction(String rawResponse) {
		if (rawResponse == null || rawResponse.isBlank()) {
			throw new InvalidExtractionException("Model returned an empty response.");
		}
		String json = stripCodeFences(rawResponse);
		LlmExtraction extraction;
		try {
			extraction = objectMapper.readValue(json, LlmExtraction.class);
		} catch (JacksonException e) {
			throw new InvalidExtractionException("Model response was not valid JSON.", e);
		}
		if (extraction == null || extraction.summary() == null || extraction.summary().isBlank()) {
			throw new InvalidExtractionException("Model response did not include a summary.");
		}
		return extraction;
	}

	static String stripCodeFences(String rawResponse) {
		String trimmed = rawResponse.trim();
		if (trimmed.startsWith("```")) {
			int firstNewline = trimmed.indexOf('\n');
			if (firstNewline >= 0) {
				trimmed = trimmed.substring(firstNewline + 1);
			}
			if (trimmed.endsWith("```")) {
				trimmed = trimmed.substring(0, trimmed.length() - 3).trim();
			}
		}
		return trimmed;
	}

	NoteResponse buildResponse(String noteId, LlmExtraction extraction, String noteText, LocalDate today) {
		List<ActionItem> items = new ArrayList<>();
		if (extraction.actionItems() != null) {
			for (ActionItem item : extraction.actionItems()) {
				if (item == null || item.task() == null || item.task().isBlank()) {
					continue;
				}
				String owner = cleanNullable(item.owner());
				if (owner != null && !isOwnerGrounded(owner, noteText)) {
					owner = null;
				}
				String dueDate = cleanNullable(item.dueDate());
				if (dueDate != null && !isDueDateGrounded(dueDate, noteText, today)) {
					dueDate = null;
				}
				items.add(new ActionItem(
						UUID.randomUUID().toString(),
						item.task().trim(),
						owner,
						dueDate,
						normalizePriority(item.priority()),
						false));
			}
		}
		return new NoteResponse(noteId, extraction.summary().trim(), items);
	}

	static String normalizePriority(String priority) {
		if (priority == null) {
			return "medium";
		}
		String value = priority.trim().toLowerCase(Locale.ROOT);
		return switch (value) {
			case "high", "medium", "low" -> value;
			default -> "medium";
		};
	}

	static boolean isOwnerGrounded(String owner, String noteText) {
		String candidate = owner.trim().toLowerCase(Locale.ROOT);
		if (candidate.isEmpty()) {
			return false;
		}
		return noteText.toLowerCase(Locale.ROOT).contains(candidate);
	}

	static boolean isDueDateGrounded(String dueDate, String noteText, LocalDate today) {
		LocalDate date;
		try {
			date = LocalDate.parse(dueDate);
		} catch (DateTimeException e) {
			return false;
		}
		String source = noteText.toLowerCase(Locale.ROOT);
		if (source.contains(dueDate.toLowerCase(Locale.ROOT))) {
			return true;
		}

		int day = date.getDayOfMonth();
		int month = date.getMonthValue();
		String numeric = "(?s).*\\b0?" + day + "[/.-]0?" + month + "\\b.*";
		if (Pattern.compile(numeric).matcher(source).matches()) {
			return true;
		}

		String monthName = date.getMonth().name().toLowerCase(Locale.ROOT);
		String shortMonth = monthName.substring(0, 3);
		String dayPattern = "\\b0?" + day + "(?:st|nd|rd|th)?\\b";
		String monthPattern = "\\b(?:" + monthName + "|" + shortMonth + ")\\b";
		if (Pattern.compile("(?s).*" + dayPattern + ".*" + monthPattern + ".*").matcher(source).matches()
				|| Pattern.compile("(?s).*" + monthPattern + ".*" + dayPattern + ".*").matcher(source).matches()) {
			return true;
		}

		String weekday = date.getDayOfWeek().name().toLowerCase(Locale.ROOT);
		if (Pattern.compile("(?s).*\\b" + weekday + "\\b.*").matcher(source).matches()
				&& !date.isBefore(today)
				&& !date.isAfter(today.plusDays(7))) {
			return true;
		}
		if (date.equals(today) && containsAny(source, "today", "tonight", "eod", "end of day")) {
			return true;
		}
		return date.equals(today.plusDays(1)) && containsAny(source, "tomorrow");
	}

	private static boolean containsAny(String source, String... phrases) {
		for (String phrase : phrases) {
			String pattern = "(?s).*\\b" + Pattern.quote(phrase) + "\\b.*";
			if (Pattern.compile(pattern).matcher(source).matches()) {
				return true;
			}
		}
		return false;
	}

	private static String cleanNullable(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return value.trim();
	}

	public record NoteSummary(String id, String summary, String createdAt, int actionCount) {
	}

	public static class NoteProcessingException extends RuntimeException {

		private final String noteId;

		public NoteProcessingException(String noteId, String message, Throwable cause) {
			super(message, cause);
			this.noteId = noteId;
		}

		public String getNoteId() {
			return noteId;
		}
	}

	private static class InvalidExtractionException extends RuntimeException {

		InvalidExtractionException(String message) {
			super(message);
		}

		InvalidExtractionException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
