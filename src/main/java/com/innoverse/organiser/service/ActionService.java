package com.innoverse.organiser.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

import org.springframework.stereotype.Service;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.ActionPatch;
import com.innoverse.organiser.store.NoteStore;

/**
 * Read/write operations over action items stored across all notes.
 *
 * <p>Actions are flattened from every stored note and filtered/sorted in memory;
 * the JSON store remains the single source of truth. Smart sorting and the focus
 * view are deliberately small, explainable rules (not ML) so their behaviour is
 * deterministic and easy to test.
 */
@Service
public class ActionService {

	private final NoteStore store;

	public ActionService(NoteStore store) {
		this.store = store;
	}

	/** Convenience overload for callers that only need the default filter/sort. */
	public List<ActionItem> list(String filter) {
		return list(filter, null, null);
	}

	/**
	 * Lists actions according to the query parameters used by {@code GET /actions}.
	 *
	 * <p>{@code view=focus} takes precedence over {@code filter} and {@code sort}.
	 * {@code sort=smart} sorts the filtered pending items by urgency. Unknown filters
	 * fail loudly with {@link IllegalArgumentException}; unknown sort/view values are
	 * treated as the default.
	 */
	public List<ActionItem> list(String filter, String sort, String view) {
		if ("focus".equalsIgnoreCase(view)) {
			return focusToday();
		}
		List<ActionItem> items = applyFilter(filter);
		if ("smart".equalsIgnoreCase(sort)) {
			return smartSort(items);
		}
		return items;
	}

	/**
	 * Applies the public filter vocabulary: all, pending, due, overdue, done.
	 * {@code due} means not done and has any due date; {@code overdue} means due
	 * before today. Overdue is computed on read so it never becomes stale.
	 */
	private List<ActionItem> applyFilter(String filter) {
		String normalized = (filter == null || filter.isBlank())
				? "all"
				: filter.trim().toLowerCase(Locale.ROOT);
		List<ActionItem> all = flatten();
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

	/** Collects every action item from every stored note into a single list. */
	private List<ActionItem> flatten() {
		List<ActionItem> all = new ArrayList<>();
		for (NoteStore.StoredNote note : store.readAll()) {
			if (note.actionItems() != null) {
				all.addAll(note.actionItems());
			}
		}
		return all;
	}

	/**
	 * Smart sort for pending items:
	 * 1. overdue — earliest due date first
	 * 2. due today
	 * 3. due within 7 days — soonest first
	 * 4. high priority
	 * 5. medium priority
	 * 6. low priority
	 *
	 * <p>Overdue items dominate priority: a low-priority overdue task appears before
	 * a high-priority task with no near deadline. Items without a date float to the
	 * end within the same rank. Done items are always excluded.
	 */
	private List<ActionItem> smartSort(List<ActionItem> items) {
		LocalDate today = LocalDate.now();
		LocalDate horizon = today.plusDays(7);
		return items.stream()
				.filter(a -> !isDone(a))
				.sorted(Comparator
						.comparingInt((ActionItem a) -> rank(a, today, horizon))
						.thenComparing(a -> sortDateKey(a)))
				.toList();
	}

	/**
	 * Returns the urgency bucket for smart sorting: 0 overdue, 1 today, 2 within
	 * seven days, then 3/4/5 for high/medium/low priority. Malformed or missing dates
	 * fall back to priority rather than throwing.
	 */
	private int rank(ActionItem item, LocalDate today, LocalDate horizon) {
		LocalDate dueDate = parseDate(item.dueDate());
		if (dueDate != null) {
			if (dueDate.isBefore(today)) {
				return 0;
			}
			if (dueDate.equals(today)) {
				return 1;
			}
			if (!dueDate.isAfter(horizon)) {
				return 2;
			}
		}
		String priority = item.priority() == null ? "low" : item.priority();
		return switch (priority) {
			case "high" -> 3;
			case "medium" -> 4;
			default -> 5;
		};
	}

	/**
	 * Today's focus = pending items that are overdue, due today, or high priority.
	 * Deliberately narrow: a focus view with every task is not useful, and done
	 * items never appear.
	 */
	private List<ActionItem> focusToday() {
		LocalDate today = LocalDate.now();
		LocalDate horizon = today.plusDays(7);
		return flatten().stream()
				.filter(a -> !isDone(a))
				.filter(a -> {
					if ("high".equals(a.priority())) {
						return true;
					}
					LocalDate dueDate = parseDate(a.dueDate());
					return dueDate != null && !dueDate.isAfter(today);
				})
				.sorted(Comparator
						.comparingInt((ActionItem a) -> rank(a, today, horizon))
						.thenComparing(a -> sortDateKey(a)))
				.toList();
	}

	/**
	 * Marks an action done or not done and persists the change. A missing
	 * {@code done} field is rejected; an unknown id raises {@link NoSuchElementException}.
	 */
	public ActionItem setDone(String id, ActionPatch patch) {
		if (patch == null || patch.done() == null) {
			throw new IllegalArgumentException("Request body must include 'done' (true or false)");
		}
		return store.updateActionDone(id, patch.done())
				.orElseThrow(() -> new NoSuchElementException("Action not found: " + id));
	}

	/**
	 * Permanently removes every completed action from the store. Returns how many
	 * actions were removed so the API can report it back to the UI.
	 */
	public int clearCompleted() {
		return store.deleteCompletedActions();
	}

	private static boolean isDone(ActionItem item) {
		return item != null && Boolean.TRUE.equals(item.done());
	}

	private static boolean isOverdue(ActionItem item) {
		LocalDate dueDate = parseDate(item.dueDate());
		return dueDate != null && dueDate.isBefore(LocalDate.now());
	}

	/** Parses an ISO due date, returning {@code null} for missing or malformed values. */
	private static LocalDate parseDate(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(value);
		} catch (DateTimeParseException e) {
			return null;
		}
	}

	/** Date tie-breaker for sorting; items without a valid date sort last. */
	private static String sortDateKey(ActionItem item) {
		return parseDate(item.dueDate()) == null ? "9999-12-31" : item.dueDate();
	}
}
