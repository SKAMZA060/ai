package com.innoverse.organiser.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ActionItem(
		String id,
		String task,
		String owner,
		@JsonProperty("due_date") String dueDate,
		String priority,
		Boolean done) {

	public ActionItem {
		if (done == null) {
			done = false;
		}
	}
}
