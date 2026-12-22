package com.innoverse.organiser.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmExtraction(
		String summary,
		@JsonProperty("action_items") List<ActionItem> actionItems) {
}
