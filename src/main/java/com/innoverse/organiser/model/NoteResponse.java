package com.innoverse.organiser.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response returned by {@code POST /notes}.
 *
 * <p>{@code actionItems} serialises as {@code action_items} to match the API
 * contract. {@code warnings} explains any item or field the evidence validator
 * dropped; an empty list means every stored field was grounded in the note.
 */
public record NoteResponse(
		String id,
		String summary,
		@JsonProperty("action_items") List<ActionItem> actionItems,
		List<String> warnings) {

	public NoteResponse {
		if (actionItems == null) {
			actionItems = List.of();
		}
		if (warnings == null) {
			warnings = List.of();
		}
	}

	public NoteResponse(String id, String summary, List<ActionItem> actionItems) {
		this(id, summary, actionItems, List.of());
	}
}
