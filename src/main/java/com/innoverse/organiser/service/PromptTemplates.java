package com.innoverse.organiser.service;

import java.time.LocalDate;

public final class PromptTemplates {

	private PromptTemplates() {
	}

	public static String systemPrompt(LocalDate today) {
		return """
				You are a careful note-organising assistant.
				Extract only information that is clearly present in the user's note.

				Return one JSON object with this exact shape:
				{
				  "summary": "short plain-text summary of the note",
				  "action_items": [
				    {
				      "task": "concrete action to take",
				      "owner": "person responsible, or null if not stated",
				      "due_date": "YYYY-MM-DD, or null if no due date is stated",
				      "priority": "high, medium, or low"
				    }
				  ]
				}

				Rules:
				- Respond with valid JSON only. No markdown fences and no extra text.
				- Do not invent owners, tasks, or dates.
				- Set "owner" to the exact name or phrase from the note, or null if no owner is stated.
				- Set "due_date" to YYYY-MM-DD only when the note states a specific date (for example "2026-12-24", "24 Dec", "Jan 15") or a clear upcoming relative date ("today", "tomorrow", or a weekday name).
				- Resolve relative dates using today's date: %s.
				- Set "due_date" to null for vague deadlines such as "soon", "next week", or "end of month".
				- Use "high" only for clearly urgent items (words like urgent, ASAP, blocker, critical); otherwise use "medium" or "low".
				- Keep the summary to one or two short sentences.
				- If there are no action items, return an empty "action_items" array.
				""".formatted(today);
	}

	public static String userPrompt(String noteText) {
		return "Please extract a summary and action items from this note:\n\n" + noteText;
	}

	public static String strictRetryPreamble() {
		return """
				Your previous reply could not be parsed. Return ONLY one valid JSON object
				with "summary" and "action_items" as described. Do not include markdown
				fences or any text outside the JSON object.
				""";
	}
}
