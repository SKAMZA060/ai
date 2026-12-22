package com.innoverse.organiser.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

import org.springframework.stereotype.Service;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.ActionPatch;
import com.innoverse.organiser.store.NoteStore;

@Service
public class ActionService {

	private final NoteStore store;

	public ActionService(NoteStore store) {
		this.store = store;
	}

	public List<ActionItem> list(String filter) {
		String normalized = (filter == null || filter.isBlank())
				? "all"
				: filter.trim().toLowerCase(Locale.ROOT);
		List<ActionItem> all = new ArrayList<>();
		for (NoteStore.StoredNote note : store.readAll()) {
			if (note.actionItems() != null) {
				all.addAll(note.actionItems());
			}
		}
		return switch (normalized) {
			case "all" -> all;
			case "pending" -> all.stream().filter(a -> !isDone(a)).toList();
			case "due" -> all.stream()
					.filter(a -> !isDone(a) && a.dueDate() != null)
					.toList();
			case "overdue" -> all.stream()
					.filter(a -> !isDone(a) && a.dueDate() != null && isOverdue(a))
					.toList();
			case "done" -> all.stream().filter(ActionService::isDone).toList();
			default -> throw new IllegalArgumentException(
					"Unknown filter '" + filter + "'. Use: all, pending, due, overdue, done");
		};
	}

	public ActionItem setDone(String id, ActionPatch patch) {
		if (patch == null || patch.done() == null) {
			throw new IllegalArgumentException("Request body must include 'done' (true or false)");
		}
		return store.updateActionDone(id, patch.done())
				.orElseThrow(() -> new NoSuchElementException("Action not found: " + id));
	}

	private static boolean isDone(ActionItem item) {
		return item != null && Boolean.TRUE.equals(item.done());
	}

	private static boolean isOverdue(ActionItem item) {
		try {
			return LocalDate.parse(item.dueDate()).isBefore(LocalDate.now());
		} catch (DateTimeParseException e) {
			return false;
		}
	}
}
