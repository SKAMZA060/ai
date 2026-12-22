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

/**
 * Orchestrates the note-processing pipeline.
 *
 * <p>Steps: validate the request, call the LLM via {@link LlmClient} (retrying once
 * with stricter JSON instructions if parsing fails), validate every extracted field
 * against evidence quotes from the source note, and persist the result via
 * {@link NoteStore}. If the LLM call or parsing still fails, the raw note is saved
 * with a failed status so no user input is lost.
 *
 * <p>The model output is treated as untrusted: a field survives only when its value
 * and its supporting evidence quote are both grounded in the source note. Items
 * without verifiable task evidence are dropped completely.
 */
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

	/** Slim note index for {@code GET /notes}; omits raw text and action details. */
	public List<NoteSummary> listNotes() {
		return noteStore.readAll().stream()
				.map(note -> new NoteSummary(
						note.id(),
						note.summary(),
						note.createdAt(),
						note.actionItems() == null ? 0 : note.actionItems().size()))
				.toList();
	}

	/** Returns the full stored note, including raw text, for debugging and the frontend. */
	public Optional<NoteStore.StoredNote> findNote(String id) {
		return noteStore.find(id);
	}

	/**
	 * Processes one raw note request.
	 *
	 * @throws IllegalArgumentException when the text is blank or exceeds the input cap
	 * @throws NoteProcessingException when the LLM fails or keeps returning unusable JSON;
	 *                                  the raw note is already saved as a failed note
	 */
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
		try {
			LlmExtraction extraction = requestExtraction(noteText);
			NoteResponse response = buildResponse(noteId, extraction, noteText);
			noteStore.saveProcessed(noteText, response);
			return response;
		} catch (LlmClient.LlmException | InvalidExtractionException e) {
			noteStore.saveFailed(noteId, noteText, e.getMessage());
			throw new NoteProcessingException(noteId, e.getMessage(), e);
		}
	}

	/**
	 * Calls the model once, then retries once with {@link PromptTemplates#RETRY_SYSTEM}
	 * if the first response cannot be parsed. Retrying is bounded to one extra call.
	 */
	private LlmExtraction requestExtraction(String noteText) {
		String userPrompt = PromptTemplates.userPrompt(noteText);
		String rawResponse = llmClient.complete(PromptTemplates.SYSTEM, userPrompt);
		try {
			return parseExtraction(rawResponse);
		} catch (InvalidExtractionException firstFailure) {
			String retryResponse = llmClient.complete(PromptTemplates.RETRY_SYSTEM, userPrompt);
			return parseExtraction(retryResponse);
		}
	}

	/**
	 * Parses the model response into the extraction DTO, tolerating optional markdown
	 * fences and requiring a non-blank summary.
	 */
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

	/** Removes a surrounding {@code ```json ... ```} fence if the model ignored instructions. */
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

	/**
	 * Converts raw LLM extraction into a validated response.
	 *
	 * <p>Each item needs a verifiable task quote; owner and due date are kept only
	 * when both the value and its evidence quote are grounded in the note. Dropped
	 * data is reported through {@code warnings} rather than silently discarded.
	 */
	NoteResponse buildResponse(String noteId, LlmExtraction extraction, String noteText) {
		List<String> warnings = new ArrayList<>();
		List<ActionItem> items = new ArrayList<>();

		if (extraction.actionItems() != null) {
			for (LlmExtraction.RawActionItem raw : extraction.actionItems()) {
				if (raw == null || raw.task() == null || raw.task().isBlank()) {
					continue;
				}

				if (!quoteInSource(raw.taskEvidence(), noteText)) {
					warnings.add("Dropped item '" + truncate(raw.task())
							+ "' — task evidence not verifiable");
					continue;
				}

				String owner = validateOwnerWithEvidence(
						raw.owner(), raw.ownerEvidence(), noteText, raw.task(), warnings);
				String dueDate = validateDueDateWithEvidence(
						raw.dueDate(), raw.dueDateEvidence(), noteText, raw.task(), warnings);

				items.add(new ActionItem(
						UUID.randomUUID().toString(),
						raw.task().trim(),
						raw.taskEvidence().trim(),
						owner,
						owner != null ? raw.ownerEvidence().trim() : null,
						dueDate,
						dueDate != null ? raw.dueDateEvidence().trim() : null,
						normalizePriority(raw.priority()),
						false,
						noteId));
			}
		}
		return new NoteResponse(noteId, extraction.summary().trim(), items, warnings);
	}

	/**
	 * Keeps an owner only when the evidence quote exists in the note, the owner name
	 * exists in the note, and the evidence actually contains the name.
	 */
	private String validateOwnerWithEvidence(String owner, String evidence, String source,
			String task, List<String> warnings) {
		if (owner == null || owner.isBlank()) {
			return null;
		}
		String trimmedOwner = owner.trim();
		if (!quoteInSource(evidence, source)) {
			warnings.add("Dropped owner '" + trimmedOwner + "' on '" + truncate(task)
					+ "' — owner evidence not verifiable");
			return null;
		}
		if (!quoteInSource(trimmedOwner, source)) {
			warnings.add("Dropped owner '" + trimmedOwner + "' on '" + truncate(task)
					+ "' — name not in source");
			return null;
		}
		if (!quoteInSource(trimmedOwner, evidence)) {
			warnings.add("Dropped owner '" + trimmedOwner + "' on '" + truncate(task)
					+ "' — owner evidence does not mention name");
			return null;
		}
		return trimmedOwner;
	}

	/**
	 * Keeps a due date only when both its evidence quote and the date itself are
	 * grounded in the note. Relative phrases are rejected because they do not contain
	 * an explicit date, matching the prompt's no-relative-date rule.
	 */
	private String validateDueDateWithEvidence(String dueDate, String evidence, String source,
			String task, List<String> warnings) {
		if (dueDate == null || dueDate.isBlank()) {
			return null;
		}
		String trimmedDate = dueDate.trim();
		if (!quoteInSource(evidence, source)) {
			warnings.add("Dropped due_date '" + trimmedDate + "' on '" + truncate(task)
					+ "' — date evidence not verifiable");
			return null;
		}
		if (!looksLikeDateInText(trimmedDate, source)) {
			warnings.add("Dropped due_date '" + trimmedDate + "' on '" + truncate(task)
					+ "' — date itself not in source (relative time?)");
			return null;
		}
		if (!looksLikeDateInText(trimmedDate, evidence)) {
			warnings.add("Dropped due_date '" + trimmedDate + "' on '" + truncate(task)
					+ "' — date not in evidence quote");
			return null;
		}
		return trimmedDate;
	}

	/**
	 * Evidence quotes must appear in the source text. Whitespace and case are
	 * normalized so minor formatting differences do not cause false rejections.
	 */
	private static boolean quoteInSource(String quote, String source) {
		if (quote == null || quote.isBlank() || source == null) {
			return false;
		}
		String nq = quote.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
		String ns = source.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
		return !nq.isEmpty() && ns.contains(nq);
	}

	private static String truncate(String value) {
		if (value == null) {
			return "";
		}
		return value.length() <= 60 ? value : value.substring(0, 57) + "...";
	}

	/**
	 * Maps prompt priorities and common urgency words to the API's
	 * {@code high|medium|low} vocabulary. Unknown or missing values become {@code low}.
	 */
	static String normalizePriority(String priority) {
		if (priority == null) {
			return "low";
		}
		String value = priority.trim().toLowerCase(Locale.ROOT);
		return switch (value) {
			case "high", "urgent", "asap", "must", "blocker", "critical" -> "high";
			case "medium", "should", "important" -> "medium";
			case "low" -> "low";
			default -> "low";
		};
	}

	/**
	 * Checks whether an ISO date is explicitly represented in the text as ISO,
	 * numeric day/month, or month-name/day form. Relative words such as "tomorrow"
	 * are deliberately not accepted here.
	 */
	static boolean looksLikeDateInText(String isoDate, String text) {
		if (isoDate == null || text == null) {
			return false;
		}
		LocalDate date;
		try {
			date = LocalDate.parse(isoDate);
		} catch (DateTimeException e) {
			return false;
		}
		String source = text.toLowerCase(Locale.ROOT);
		if (source.contains(isoDate.toLowerCase(Locale.ROOT))) {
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
		return Pattern.compile("(?s).*" + dayPattern + ".*" + monthPattern + ".*").matcher(source).matches()
				|| Pattern.compile("(?s).*" + monthPattern + ".*" + dayPattern + ".*").matcher(source).matches();
	}

	/** Slim note view used by {@code GET /notes}. */
	public record NoteSummary(String id, String summary, String createdAt, int actionCount) {
	}

	/** Raised when the LLM or extraction fails after the raw note has been saved. */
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
