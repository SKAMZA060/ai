package com.innoverse.organiser.service;

/**
 * Single home for all LLM prompt text.
 *
 * <p>Keeping prompts out of controllers and services makes them reviewable and easy
 * to change. The system prompt defines the exact JSON schema and the evidence
 * requirement; the retry prompt adds stricter formatting instructions after a parse
 * failure. Relative time phrases are intentionally forbidden from being converted
 * into concrete ISO dates so the validator can reject ungrounded dates.
 */
public final class PromptTemplates {

	private PromptTemplates() {
	}

	/** Primary system prompt used for every note extraction. */
	public static final String SYSTEM = """
			You extract structured data from messy notes. Return ONLY valid JSON
			matching this schema exactly:
			{
			  "summary": "string, 2-3 sentences",
			  "action_items": [
			    {
			      "task": "string",
			      "task_evidence": "exact quote from the notes",
			      "owner": "string|null",
			      "owner_evidence": "exact quote or null",
			      "due_date": "YYYY-MM-DD|null",
			      "due_date_evidence": "exact quote or null",
			      "priority": "high|medium|low"
			    }
			  ]
			}
			Rules:
			- For every non-null field (task, owner, due_date), return the
			  EXACT quote from the notes that justifies it. If no exact quote
			  justifies a field, set that field AND its evidence to null.
			- task_evidence is required and MUST be a substring of the notes.
			- owner_evidence must be a substring that contains the owner's name.
			- due_date_evidence must be a substring that contains the date (or
			  the words that unambiguously state it, e.g. '15 January 2027').
			- Do NOT invent dates or names.
			- Do NOT convert relative time phrases ('tomorrow', 'next Monday')
			  into concrete dates. If the date is relative, use null.
			- priority: 'urgent', 'ASAP', 'must', 'blocker' -> high;
			  'should', 'important' -> medium; otherwise low.
			- If there are no action items, return an empty array.
			""";

	/** Stricter system prompt used for the single retry after an invalid response. */
	public static final String RETRY_SYSTEM = SYSTEM
			+ "\n\nCRITICAL: Return ONLY valid JSON. No markdown fences, no "
			+ "preamble, no explanation. Start with { and end with }.";

	/** Builds the user message containing the raw note text. */
	public static String userPrompt(String noteText) {
		return "Notes:\n\n" + noteText;
	}
}
