package com.innoverse.organiser.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.ActionPatch;
import com.innoverse.organiser.model.NoteResponse;
import com.innoverse.organiser.service.ActionService;
import com.innoverse.organiser.store.NoteStore;

/** Unit tests for JSON error responses and query-parameter handling in ActionController. */
class ActionControllerTest {

	@TempDir
	Path tempDir;

	@Test
	void returnsJsonErrorsForBadFilterAndBadPatch() {
		NoteStore store = new NoteStore(tempDir.resolve("notes.json").toString());
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a1", "Task", null, null, "medium", false))));
		ActionController controller = new ActionController(new ActionService(store));

		ResponseEntity<?> badFilter = controller.list("nonsense", null, null);
		assertEquals(400, badFilter.getStatusCode().value());
		assertTrue(errorMessage(badFilter).contains("Unknown filter"));

		ResponseEntity<?> focus = controller.list(null, null, "focus");
		assertEquals(200, focus.getStatusCode().value());
		assertTrue(focus.getBody() instanceof List<?>);

		ResponseEntity<?> unknownId = controller.patch("missing", new ActionPatch(true));
		assertEquals(404, unknownId.getStatusCode().value());
		assertEquals("Action not found: missing", errorMessage(unknownId));

		ResponseEntity<?> missingDone = controller.patch("a1", new ActionPatch(null));
		assertEquals(400, missingDone.getStatusCode().value());
		assertEquals("Request body must include 'done' (true or false)",
				errorMessage(missingDone));
	}

	@Test
	void clearCompletedReturnsRemovedCount() {
		NoteStore store = new NoteStore(tempDir.resolve("notes.json").toString());
		store.saveProcessed("raw note", new NoteResponse("n1", "Summary", List.of(
				new ActionItem("a1", "Pending", null, null, "medium", false),
				new ActionItem("a2", "Done", null, null, "high", true))));
		ActionController controller = new ActionController(new ActionService(store));

		ResponseEntity<?> response = controller.clearCompleted();

		assertEquals(200, response.getStatusCode().value());
		assertEquals(1, ((Map<?, ?>) response.getBody()).get("removed"));
	}

	private static String errorMessage(ResponseEntity<?> response) {
		return ((Map<?, ?>) response.getBody()).get("error").toString();
	}
}
