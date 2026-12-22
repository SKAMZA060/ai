package com.innoverse.organiser.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Shape of the JSON returned by the LLM.
 *
 * <p>The prompt uses snake_case keys; this record maps them to Java names.
 * Unknown fields are ignored so prompt/schema additions do not break parsing.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmExtraction(
		String summary,
		@JsonProperty("action_items") List<RawActionItem> actionItems) {

	/**
	 * A raw action item exactly as returned by the model, including evidence quotes.
	 * {@code NoteService} validates every value and quote before creating an
	 * {@code ActionItem}; nothing here is stored directly.
	 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record RawActionItem(
			String task,
			@JsonProperty("task_evidence") String taskEvidence,
			String owner,
			@JsonProperty("owner_evidence") String ownerEvidence,
			@JsonProperty("due_date") String dueDate,
			@JsonProperty("due_date_evidence") String dueDateEvidence,
			String priority) {
	}
}
