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

class NoteServiceTest {

	@TempDir
	Path tempDir;

	@Test
	void keepsGroundedFieldsAndDropsInventedOnes() {
		StubLlmClient llm = new StubLlmClient("""
				{
				  "summary": "Login fix and report.",
				  "action_items": [
				    {"task": "Fix login", "owner": "Alice", "due_date": "2026-12-23", "priority": "high"},
				    {"task": "Send report", "owner": "Bob", "due_date": "2027-01-30", "priority": "urgent"}
				  ]
				}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(
				new NoteRequest("Alice will fix login by 2026-12-23. Send the report soon."));

		assertEquals("Login fix and report.", response.summary());
		assertEquals(2, response.actionItems().size());

		ActionItem first = response.actionItems().get(0);
		assertNotNull(first.id());
		assertEquals("Alice", first.owner());
		assertEquals("2026-12-23", first.dueDate());
		assertEquals("high", first.priority());
		assertFalse(first.done());

		ActionItem second = response.actionItems().get(1);
		assertNull(second.owner());
		assertNull(second.dueDate());
		assertEquals("medium", second.priority());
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
		assertTrue(llm.systemPrompts.get(1).contains("Return ONLY one valid JSON object"));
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
	void acceptsRelativeTomorrowDate() {
		String tomorrow = LocalDate.now().plusDays(1).toString();
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Tomorrow plan","action_items":[
				  {"task":"Send it","owner":"Alice","due_date":"%s","priority":"low"}
				]}
				""".formatted(tomorrow));
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Alice will send it tomorrow."));

		assertEquals(tomorrow, response.actionItems().get(0).dueDate());
	}

	@Test
	void acceptsMonthNameDates() {
		StubLlmClient llm = new StubLlmClient("""
				{"summary":"Plan","action_items":[
				  {"task":"Send report","owner":null,"due_date":"2027-02-03","priority":"medium"}
				]}
				""");
		NoteService service = service(llm);

		NoteResponse response = service.process(new NoteRequest("Send report by 3 Feb"));

		assertEquals("2027-02-03", response.actionItems().get(0).dueDate());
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
		NoteResponse response = new NoteResponse(
				"n1",
				"Summary",
				List.of(new ActionItem("a1", "Task", "Alice", "2026-12-24", "high", false)));

		String json = new ObjectMapper().writeValueAsString(response);

		assertTrue(json.contains("\"action_items\""));
		assertTrue(json.contains("\"due_date\""));
		assertTrue(json.contains("\"task\""));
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
