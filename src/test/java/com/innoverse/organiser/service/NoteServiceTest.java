package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.NoteRequest;
import com.innoverse.organiser.model.NoteResponse;
import com.innoverse.organiser.store.NoteStore;

import tools.jackson.databind.ObjectMapper;

/** Unit tests for evidence-verified extraction, retry, failure storage, and note helpers. */
class NoteServiceTest {

	@TempDir
	Path tempDir;

	@Test
	void keepsVerifiedEvidenceAndDropsUnverifiableFields() {
		StubLlmClient llm = new StubLlmClient("""
				{
				  "summary": "Login fix and report.",
				  "action_items": [
				    {
				      "task": "Fix login",
				      "task_evidence": "Alice will fix login by 2026-12-23",
				      "owner": "Alice",
				      "owner_evidence": "Alice will fix login",
				      "due_date": "2026-12-23",
				      "due_date_evidence": "by 2026-12-23",
				      "priority": "high"
				    },
				    {
				      "task": "Send report",
				      "task_evidence": "Send the report soon",
				      "owner": "Bob",
				      "owner_evidence": "Bob",
				      "due_date": "2027-01-30",
				      "due_date_evidence": "2027-01-30",
				      "priority": "urgent"
				    }
				  ]
				}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(
				new NoteRequest("Alice will fix login by 2026-12-23. Send the report soon."));

		assertEquals("Login fix and report.", response.summary());
		assertEquals(2, response.actionItems().size());
		assertEquals(2, response.warnings().size());
		assertTrue(response.warnings().stream().anyMatch(w -> w.contains("owner evidence not verifiable")));
		assertTrue(response.warnings().stream().anyMatch(w -> w.contains("date evidence not verifiable")));

		ActionItem first = response.actionItems().get(0);
		assertNotNull(first.id());
		assertEquals("Alice", first.owner());
		assertEquals("Alice will fix login", first.ownerEvidence());
		assertEquals("2026-12-23", first.dueDate());
		assertEquals("by 2026-12-23", first.dueDateEvidence());
		assertEquals("Alice will fix login by 2026-12-23", first.taskEvidence());
		assertEquals("high", first.priority());
		assertEquals(response.id(), first.sourceNoteId());
		assertFalse(first.done());

		ActionItem second = response.actionItems().get(1);
		assertNull(second.owner());
		assertNull(second.ownerEvidence());
		assertNull(second.dueDate());
		assertNull(second.dueDateEvidence());
		assertEquals("Send the report soon", second.taskEvidence());
		assertEquals("high", second.priority());
		assertEquals(response.id(), second.sourceNoteId());
	}

	@Test
	void dropsWholeItemWhenTaskEvidenceIsNotInSource() {
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Plan","action_items":[
				  {
				    "task":"Fix login",
				    "task_evidence":"this quote is not in the note",
				    "owner":"Alice",
				    "owner_evidence":"Alice",
				    "due_date":"2026-12-23",
				    "due_date_evidence":"2026-12-23",
				    "priority":"high"
				  }
				]}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Alice will fix login by 2026-12-23."));

		assertTrue(response.actionItems().isEmpty());
		assertEquals(1, response.warnings().size());
		assertTrue(response.warnings().get(0).contains("task evidence not verifiable"));
	}

	@Test
	void dropsOwnerWhenEvidenceDoesNotSupportName() {
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Plan","action_items":[
				  {
				    "task":"Fix login",
				    "task_evidence":"Alice will fix login",
				    "owner":"Alice",
				    "owner_evidence":"fix login",
				    "due_date":null,
				    "due_date_evidence":null,
				    "priority":"medium"
				  }
				]}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Alice will fix login."));

		assertEquals(1, response.actionItems().size());
		assertNull(response.actionItems().get(0).owner());
		assertNull(response.actionItems().get(0).ownerEvidence());
		assertEquals(1, response.warnings().size());
		assertTrue(response.warnings().get(0).contains("owner evidence does not mention name"));
	}

	@Test
	void matchesEvidenceAcrossWhitespaceDifferences() {
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Plan","action_items":[
				  {
				    "task":"Fix login",
				    "task_evidence":"Alice will fix login by 2026-12-23",
				    "owner":null,
				    "owner_evidence":null,
				    "due_date":null,
				    "due_date_evidence":null,
				    "priority":"low"
				  }
				]}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Alice will fix login\nby 2026-12-23."));

		assertEquals(1, response.actionItems().size());
		assertTrue(response.warnings().isEmpty());
	}

	@Test
	void retriesOnceWhenModelReturnsInvalidJson() {
		StubLlmClient llm = new StubLlmClient(
				"this is not json",
				"{\"summary\":\"Recovered\",\"action_items\":[]}");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("quick note"));

		assertEquals("Recovered", response.summary());
		assertEquals(2, llm.systemPrompts.size());
		assertEquals(PromptTemplates.SYSTEM, llm.systemPrompts.get(0));
		assertEquals(PromptTemplates.RETRY_SYSTEM, llm.systemPrompts.get(1));
		assertTrue(llm.systemPrompts.get(1).contains("CRITICAL"));
	}

	@Test
	void storesRawNoteWhenModelKeepsReturningGarbage() {
		StubLlmClient llm = new StubLlmClient("nope", "still nope");
		NoteService service = service(llm);

		NoteService.NoteProcessingException error = assertThrows(NoteService.NoteProcessingException.class,
				() -> service.process(new NoteRequest("my raw note")));

		List<NoteStore.StoredNote> stored = serviceStore.readAll();
		assertEquals(1, stored.size());
		assertEquals("failed", stored.get(0).status());
		assertEquals("my raw note", stored.get(0).rawText());
		assertEquals(error.getNoteId(), stored.get(0).id());
	}

	@Test
	void dropsRelativeDateEvenWhenEvidenceIsGrounded() {
		String tomorrow = LocalDate.now().plusDays(1).toString();
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Tomorrow plan","action_items":[
				  {
				    "task":"Send it",
				    "task_evidence":"Alice will send it tomorrow",
				    "owner":"Alice",
				    "owner_evidence":"Alice",
				    "due_date":"%s",
				    "due_date_evidence":"tomorrow",
				    "priority":"low"
				  }
				]}
				""".formatted(tomorrow));
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Alice will send it tomorrow."));

		assertNull(response.actionItems().get(0).dueDate());
		assertNull(response.actionItems().get(0).dueDateEvidence());
		assertEquals(1, response.warnings().size());
		assertTrue(response.warnings().get(0).contains("relative time?"));
	}

	@Test
	void acceptsMonthNameDateWhenEvidenceMentionsIt() {
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Plan","action_items":[
				  {
				    "task":"Send report",
				    "task_evidence":"Send report by 3 Feb",
				    "owner":null,
				    "owner_evidence":null,
				    "due_date":"2027-02-03",
				    "due_date_evidence":"3 Feb",
				    "priority":"medium"
				  }
				]}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Send report by 3 Feb"));

		assertEquals("2027-02-03", response.actionItems().get(0).dueDate());
		assertEquals("3 Feb", response.actionItems().get(0).dueDateEvidence());
		assertTrue(response.warnings().isEmpty());
	}

	@Test
	void stripsMarkdownCodeFences() {
		StubLlmClient llm = new StubLlmClient("```json\n{\"summary\":\"Hi\",\"action_items\":[]}\n```");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("hello"));

		assertEquals("Hi", response.summary());
	}

	@Test
	void listsSlimNoteSummariesAndFindsFullNote() {
		NoteStore store = new NoteStore(tempDir.resolve("notes.json").toString());
		store.saveProcessed("raw note text", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a1", "Task", null, null, "medium", false))));
		NoteService service = new NoteService(new StubLlmClient(), store);

		List<NoteService.NoteSummary> summaries = service.listNotes();
		assertEquals(1, summaries.size());
		assertEquals("n1", summaries.get(0).id());
		assertEquals("Summary", summaries.get(0).summary());
		assertEquals(1, summaries.get(0).actionCount());
		assertTrue(service.findNote("n1").isPresent());
		assertEquals("raw note text", service.findNote("n1").get().rawText());
		assertTrue(service.findNote("missing").isEmpty());
	}

	@Test
	void serializesResponseWithSnakeCaseFieldNames() {
		ActionItem item = new ActionItem(
				"a1", "Task", "source quote", "Alice", "Alice quote",
				"2026-12-24", "24 Dec quote", "high", false, "n1");
		NoteResponse response = new NoteResponse("n1", "Summary", List.of(item), List.of("warning"));

		String json = new ObjectMapper().writeValueAsString(response);

		assertTrue(json.contains("\"action_items\""));
		assertTrue(json.contains("\"due_date\""));
		assertTrue(json.contains("\"taskEvidence\""));
		assertTrue(json.contains("\"ownerEvidence\""));
		assertTrue(json.contains("\"dueDateEvidence\""));
		assertTrue(json.contains("\"sourceNoteId\""));
		assertTrue(json.contains("\"warnings\""));
	}

	@Test
	void promptRequiresEvidenceAndForbidsRelativeDateConversion() {
		assertTrue(PromptTemplates.SYSTEM.contains("task_evidence"));
		assertTrue(PromptTemplates.SYSTEM.contains("Do NOT convert relative time phrases"));
		assertTrue(PromptTemplates.RETRY_SYSTEM.startsWith(PromptTemplates.SYSTEM));
	}

	private NoteStore serviceStore;

	private NoteService service(StubLlmClient llm) {
		serviceStore = new NoteStore(tempDir.resolve("notes.json").toString());
		return new NoteService(llm, serviceStore);
	}

	private static class StubLlmClient extends LlmClient {

		private final Deque<String> responses;
		private final List<String> systemPrompts = new ArrayList<>();

		StubLlmClient(String... responses) {
			super("test-key", "deepseek-flash");
			this.responses = new ArrayDeque<>(List.of(responses));
		}

		@Override
		public String complete(String systemPrompt, String userPrompt) {
			systemPrompts.add(systemPrompt);
			String next = responses.poll();
			if (next == null) {
				throw new LlmClient.LlmException("No stubbed response left.");
			}
			return next;
		}
	}
}
