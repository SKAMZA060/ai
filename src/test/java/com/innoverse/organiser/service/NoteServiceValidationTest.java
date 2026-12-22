package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.innoverse.organiser.model.NoteRequest;
import com.innoverse.organiser.model.NoteResponse;
import com.innoverse.organiser.store.NoteStore;

/**
 * Deterministic validator tests using mocked LLM output.
 *
 * <p>These lock the trust layer without an API key or network: the validator must
 * always drop unverifiable evidence, retry malformed JSON once, and still save the
 * raw note when both attempts fail.
 */
@ExtendWith(MockitoExtension.class)
class NoteServiceValidationTest {

	@Mock
	LlmClient llm;

	@Mock
	NoteStore store;

	@InjectMocks
	NoteService service;

	private static final String VALID_RESPONSE = """
			{"summary":"Test summary",
			 "action_items":[
			   {"task":"Send report",
			    "task_evidence":"Send report",
			    "owner":"Alice",
			    "owner_evidence":"Alice will send it",
			    "due_date":"2027-01-15",
			    "due_date_evidence":"by 2027-01-15",
			    "priority":"medium"}
			 ]}
			""";

	@Test
	void acceptsValidResponse() {
		String text = "Alice will send it by 2027-01-15. Send report.";
		when(llm.complete(anyString(), anyString())).thenReturn(VALID_RESPONSE);

		NoteResponse response = service.process(new NoteRequest(text));

		assertEquals(1, response.actionItems().size());
		assertEquals("Alice", response.actionItems().get(0).owner());
		assertEquals("2027-01-15", response.actionItems().get(0).dueDate());
		assertTrue(response.warnings().isEmpty());
	}

	@Test
	void dropsHallucinatedDueDate() {
		String text = "Send report to Alice ASAP. No deadline given.";
		String bad = """
				{"summary":"s",
				 "action_items":[
				   {"task":"Send report",
				    "task_evidence":"Send report",
				    "owner":"Alice",
				    "owner_evidence":"to Alice",
				    "due_date":"2027-06-01",
				    "due_date_evidence":"by 2027-06-01",
				    "priority":"high"}
				 ]}
				""";
		when(llm.complete(anyString(), anyString())).thenReturn(bad);

		NoteResponse response = service.process(new NoteRequest(text));

		assertEquals(1, response.actionItems().size());
		assertNull(response.actionItems().get(0).dueDate());
		assertEquals(1, response.warnings().stream()
				.filter(w -> w.contains("due_date")).count());
	}

	@Test
	void dropsHallucinatedOwner() {
		String text = "Send report before Friday. No named owner.";
		String bad = """
				{"summary":"s",
				 "action_items":[
				   {"task":"Send report",
				    "task_evidence":"Send report",
				    "owner":"Bob",
				    "owner_evidence":"Bob will do it",
				    "due_date":null,
				    "due_date_evidence":null,
				    "priority":"medium"}
				 ]}
				""";
		when(llm.complete(anyString(), anyString())).thenReturn(bad);

		NoteResponse response = service.process(new NoteRequest(text));

		assertEquals(1, response.actionItems().size());
		assertNull(response.actionItems().get(0).owner());
		assertTrue(response.warnings().stream().anyMatch(w -> w.contains("owner")));
	}

	@Test
	void dropsItemWhenTaskEvidenceNotInSource() {
		String text = "Totally unrelated text about the weather.";
		String bad = """
				{"summary":"s",
				 "action_items":[
				   {"task":"Call the bank",
				    "task_evidence":"Call the bank tomorrow",
				    "owner":null,
				    "owner_evidence":null,
				    "due_date":null,
				    "due_date_evidence":null,
				    "priority":"medium"}
				 ]}
				""";
		when(llm.complete(anyString(), anyString())).thenReturn(bad);

		NoteResponse response = service.process(new NoteRequest(text));

		assertTrue(response.actionItems().isEmpty());
		assertTrue(response.warnings().stream().anyMatch(w -> w.contains("task evidence")));
	}

	@Test
	void retriesOnceOnMalformedJson() {
		String text = "Alice will send it by 2027-01-15. Send report.";
		when(llm.complete(anyString(), anyString()))
				.thenReturn("not json at all")
				.thenReturn(VALID_RESPONSE);

		NoteResponse response = service.process(new NoteRequest(text));

		assertEquals(1, response.actionItems().size());
		verify(llm, times(2)).complete(anyString(), anyString());
	}

	@Test
	void failsGracefullyAfterTwoBadResponses() {
		when(llm.complete(anyString(), anyString()))
				.thenReturn("still not json")
				.thenReturn("also not json");

		assertThrows(NoteService.NoteProcessingException.class,
				() -> service.process(new NoteRequest("anything")));
		verify(llm, times(2)).complete(anyString(), anyString());
		verify(store).saveFailed(anyString(), eq("anything"), anyString());
	}

	@Test
	void normalisesPriorityValues() {
		String text = "URGENT: Send report. Alice will do it.";
		String responseJson = """
				{"summary":"s",
				 "action_items":[
				   {"task":"Send report",
				    "task_evidence":"Send report",
				    "owner":"Alice",
				    "owner_evidence":"Alice will do it",
				    "due_date":null,
				    "due_date_evidence":null,
				    "priority":"urgent"}
				 ]}
				""";
		when(llm.complete(anyString(), anyString())).thenReturn(responseJson);

		NoteResponse response = service.process(new NoteRequest(text));

		assertEquals("high", response.actionItems().get(0).priority());
	}
}
