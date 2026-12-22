package com.innoverse.organiser.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record NoteResponse(
		String id,
		String summary,
		@JsonProperty("action_items") List<ActionItem> actionItems) {
}
