package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.ActionPatch;
import com.innoverse.organiser.model.NoteResponse;
import com.innoverse.organiser.store.NoteStore;

/** Unit tests for filtering, smart prioritisation, focus view, and done persistence. */
class ActionServiceTest {

	@TempDir
	Path tempDir;

	@Test
	void flattensAndFiltersActions() {
		NoteStore store = newStore();
		LocalDate today = LocalDate.now();
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a1", "Future task", "Alice", today.plusDays(2).toString(), "high", false),
				new ActionItem("a2", "No date task", "Alice", null, "medium", false),
				new ActionItem("a3", "Overdue task", "Bob", today.minusDays(1).toString(), "high", false),
				new ActionItem("a4", "Done task", "Bob", today.plusDays(1).toString(), "low", true))));
		ActionService service = new ActionService(store);

		assertEquals(4, service.list("all").size());
		assertEquals(4, service.list(null).size());
		assertEquals(3, service.list("pending").size());
		assertEquals(2, service.list("due").size());
		assertEquals(1, service.list("overdue").size());
		assertEquals("a3", service.list("overdue").get(0).id());
		assertEquals(1, service.list("done").size());
		assertEquals("a4", service.list("done").get(0).id());
		assertThrows(IllegalArgumentException.class, () -> service.list("nonsense"));
	}

	@Test
	void setDonePersistsPreservesProvenanceAndCanBeReversed() {
		NoteStore store = newStore();
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a1", "Task", "raw task quote", "Alice", "Alice",
						null, null, "medium", false, "n1"))));
		ActionService service = new ActionService(store);

		ActionItem done = service.setDone("a1", new ActionPatch(true));
		assertTrue(done.done());
		assertEquals("raw task quote", done.taskEvidence());
		assertEquals("Alice", done.ownerEvidence());
		assertEquals("n1", done.sourceNoteId());
		assertTrue(new ActionService(newStore()).list("done").stream().anyMatch(item -> "a1".equals(item.id())));

		ActionItem reopened = service.setDone("a1", new ActionPatch(false));
		assertFalse(reopened.done());
		assertTrue(new ActionService(newStore()).list("pending").stream().anyMatch(item -> "a1".equals(item.id())));
	}

	@Test
	void smartSortRanksUrgencyAndExcludesDoneItems() {
		NoteStore store = newStore();
		LocalDate today = LocalDate.now();
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a-overdue-low", "Overdue low", null, today.minusDays(1).toString(), "low", false),
				new ActionItem("a-today-medium", "Today medium", null, today.toString(), "medium", false),
				new ActionItem("a-soon-low", "Soon low", null, today.plusDays(2).toString(), "low", false),
				new ActionItem("a-high-nodate", "High no date", null, null, "high", false),
				new ActionItem("a-medium-nodate", "Medium no date", null, null, "medium", false),
				new ActionItem("a-low-nodate", "Low no date", null, null, "low", false),
				new ActionItem("a-done-overdue", "Done overdue", null, today.minusDays(1).toString(), "high", true))));
		ActionService service = new ActionService(store);

		List<String> ids = service.list(null, "smart", null).stream().map(ActionItem::id).toList();

		assertEquals(List.of("a-overdue-low", "a-today-medium", "a-soon-low",
				"a-high-nodate", "a-medium-nodate", "a-low-nodate"), ids);
	}

	@Test
	void focusViewIncludesOverdueDueTodayAndHighPriorityOnly() {
		NoteStore store = newStore();
		LocalDate today = LocalDate.now();
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a-overdue-low", "Overdue low", null, today.minusDays(1).toString(), "low", false),
				new ActionItem("a-today-medium", "Today medium", null, today.toString(), "medium", false),
				new ActionItem("a-future-low", "Future low", null, today.plusDays(2).toString(), "low", false),
				new ActionItem("a-high-future", "High future", null, today.plusDays(10).toString(), "high", false),
				new ActionItem("a-high-nodate", "High no date", null, null, "high", false),
				new ActionItem("a-medium-nodate", "Medium no date", null, null, "medium", false),
				new ActionItem("a-done-high", "Done high", null, today.minusDays(1).toString(), "high", true))));
		ActionService service = new ActionService(store);

		List<String> ids = service.list(null, null, "focus").stream().map(ActionItem::id).toList();

		assertEquals(List.of("a-overdue-low", "a-today-medium", "a-high-future", "a-high-nodate"), ids);
	}

	@Test
	void clearCompletedRemovesOnlyDoneActionsAcrossNotes() {
		NoteStore store = newStore();
		store.saveProcessed("first note", new NoteResponse("n1", "Summary one", List.of(
				new ActionItem("a1", "Pending one", null, null, "medium", false),
				new ActionItem("a2", "Done one", null, null, "high", true))));
		store.saveProcessed("second note", new NoteResponse("n2", "Summary two", List.of(
				new ActionItem("a3", "Done two", null, null, "low", true))));
		ActionService service = new ActionService(store);

		int removed = service.clearCompleted();

		assertEquals(2, removed);
		assertEquals(List.of("a1"), service.list("all").stream().map(ActionItem::id).toList());
		assertTrue(service.list("done").isEmpty());
		assertEquals(2, store.readAll().size());

		ActionService reloaded = new ActionService(newStore());
		assertEquals(List.of("a1"), reloaded.list("all").stream().map(ActionItem::id).toList());
	}

	@Test
	void setDoneRejectsUnknownIdsAndMissingField() {
		NoteStore store = newStore();
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a1", "Task", null, null, "medium", false))));
		ActionService service = new ActionService(store);

		assertThrows(NoSuchElementException.class, () -> service.setDone("missing", new ActionPatch(true)));
		assertThrows(IllegalArgumentException.class, () -> service.setDone("a1", new ActionPatch(null)));
		assertThrows(IllegalArgumentException.class, () -> service.setDone("a1", null));
	}

	@Test
	void patchJsonDistinguishesMissingFromFalse() {
		var mapper = new tools.jackson.databind.ObjectMapper();

		assertEquals(null, mapper.readValue("{}", ActionPatch.class).done());
		assertEquals(false, mapper.readValue("{\"done\":false}", ActionPatch.class).done());
	}

	private NoteStore newStore() {
		return new NoteStore(tempDir.resolve("notes.json").toString());
	}
}
