package com.innoverse.organiser.controller;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.ActionPatch;
import com.innoverse.organiser.service.ActionService;

/**
 * HTTP endpoints for querying and updating action items:
 * {@code GET /actions} (filter/sort/view), {@code PATCH /actions/{id}}, and
 * {@code DELETE /actions/completed}.
 *
 * <p>This is a thin HTTP layer: business rules live in {@code ActionService}.
 * Errors are returned as JSON objects with an {@code error} field so the frontend
 * can display them directly: 400 for invalid filter/body, 404 for unknown ids.
 */
@RestController
@RequestMapping("/actions")
public class ActionController {

	private final ActionService service;

	public ActionController(ActionService service) {
		this.service = service;
	}

	@GetMapping
	public ResponseEntity<?> list(
			@RequestParam(value = "filter", required = false) String filter,
			@RequestParam(value = "sort", required = false) String sort,
			@RequestParam(value = "view", required = false) String view) {
		try {
			List<ActionItem> items = service.list(filter, sort, view);
			return ResponseEntity.ok(items);
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
		}
	}

	/** Permanently removes all actions currently marked done. */
	@DeleteMapping("/completed")
	public ResponseEntity<Map<String, Object>> clearCompleted() {
		int removed = service.clearCompleted();
		return ResponseEntity.ok(Map.of("removed", removed));
	}

	/** Toggles done state; returns the updated action or a JSON error response. */
	@PatchMapping("/{id}")
	public ResponseEntity<?> patch(@PathVariable String id,
			@RequestBody(required = false) ActionPatch patch) {
		try {
			return ResponseEntity.ok(service.setDone(id, patch));
		} catch (NoSuchElementException e) {
			return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
		}
	}
}
