package com.innoverse.organiser.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One action item extracted from a note.
 *
 * <p>Besides the user-visible fields ({@code task}, {@code owner},
 * {@code dueDate}, {@code priority}, {@code done}), each item carries provenance:
 * {@code taskEvidence}, {@code ownerEvidence}, and {@code dueDateEvidence} are exact
 * quotes from the source note, and {@code sourceNoteId} links the item back to the
 * note it came from. {@code NoteService} validates this evidence before storing the
 * item, so the API can explain why a field is trusted.
 *
 * <p>{@code dueDate} serialises as {@code due_date} to match the LLM schema and API
 * contract. {@code done} is boxed so missing JSON values can default to false in the
 * compact constructor.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActionItem(
		String id,
		String task,
		String taskEvidence,
		String owner,
		String ownerEvidence,
		@JsonProperty("due_date") String dueDate,
		String dueDateEvidence,
		String priority,
		Boolean done,
		String sourceNoteId) {

	public ActionItem {
		if (done == null) {
			done = false;
		}
	}

	/**
	 * Convenience constructor for simple items and tests that do not carry provenance.
	 * Production extraction uses the canonical constructor.
	 */
	public ActionItem(String id, String task, String owner, String dueDate,
			String priority, Boolean done) {
		this(id, task, null, owner, null, dueDate, null, priority, done, null);
	}
}
