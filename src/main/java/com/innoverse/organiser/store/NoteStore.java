package com.innoverse.organiser.store;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.NoteResponse;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * File-backed JSON store for notes and their extracted action items.
 *
 * <p>All public operations are synchronized and read/write the whole small JSON
 * file. This is intentionally simple: the app is single-user, the dataset is tiny,
 * and restart-safe persistence is more valuable than a database here. The store is
 * also responsible for replacing immutable {@link ActionItem} records when a
 * {@code done} flag changes.
 */
@Component
public class NoteStore {

	private final Path file;
	private final ObjectMapper objectMapper = new ObjectMapper();

	public NoteStore(
			@Value("${ORGANISER_STORAGE_PATH:${organiser.storage.path:data/notes.json}}") String filePath) {
		this.file = Path.of(filePath);
	}

	/** Appends a successfully processed note and its validated action items. */
	public synchronized void saveProcessed(String rawText, NoteResponse response) {
		StoredData data = load();
		data.notes().add(new StoredNote(
				response.id(),
				rawText,
				response.summary(),
				response.actionItems(),
				"processed",
				null,
				Instant.now().toString()));
		write(data);
	}

	/**
	 * Saves the raw note when the LLM or extraction fails, so user input is never lost.
	 * The note id is supplied by the service so it can be returned in the error response.
	 */
	public synchronized void saveFailed(String noteId, String rawText, String error) {
		StoredData data = load();
		data.notes().add(new StoredNote(
				noteId,
				rawText,
				null,
				List.of(),
				"failed",
				error,
				Instant.now().toString()));
		write(data);
	}

	/** Returns an immutable snapshot of all stored notes. */
	public synchronized List<StoredNote> readAll() {
		return List.copyOf(load().notes());
	}

	/** Finds one stored note by id (used by the {@code GET /notes/{id}} helper). */
	public synchronized Optional<StoredNote> find(String noteId) {
		return load().notes().stream()
				.filter(note -> noteId.equals(note.id()))
				.findFirst();
	}

	/** Finds an action item across all notes without mutating anything. */
	public synchronized Optional<ActionItem> findAction(String actionId) {
		return load().notes().stream()
				.filter(note -> note.actionItems() != null)
				.flatMap(note -> note.actionItems().stream())
				.filter(item -> item != null && actionId.equals(item.id()))
				.findFirst();
	}

	/**
	 * Replaces an action item with a copy whose {@code done} flag changed and persists
	 * the store. {@link ActionItem} is an immutable record, so replacement (not field
	 * mutation) is required, and all provenance fields are copied across.
	 */
	public synchronized Optional<ActionItem> updateActionDone(String actionId, boolean done) {
		StoredData data = load();
		List<StoredNote> notes = new ArrayList<>(data.notes());
		for (int noteIndex = 0; noteIndex < notes.size(); noteIndex++) {
			StoredNote note = notes.get(noteIndex);
			List<ActionItem> items = note.actionItems() == null ? List.of() : note.actionItems();
			for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
				ActionItem item = items.get(itemIndex);
				if (item != null && actionId.equals(item.id())) {
					ActionItem updated = new ActionItem(
							item.id(), item.task(), item.taskEvidence(),
							item.owner(), item.ownerEvidence(),
							item.dueDate(), item.dueDateEvidence(),
							item.priority(), done, item.sourceNoteId());
					List<ActionItem> updatedItems = new ArrayList<>(items);
					updatedItems.set(itemIndex, updated);
					notes.set(noteIndex, new StoredNote(
							note.id(), note.rawText(), note.summary(), updatedItems,
							note.status(), note.error(), note.createdAt()));
					write(new StoredData(notes));
					return Optional.of(updated);
				}
			}
		}
		return Optional.empty();
	}

	/**
	 * Removes every action item marked done from all stored notes and persists the
	 * result. The notes themselves are kept so their summaries and raw text remain
	 * available. Returns the number of action items removed.
	 */
	public synchronized int deleteCompletedActions() {
		StoredData data = load();
		List<StoredNote> notes = new ArrayList<>(data.notes());
		int removed = 0;
		for (int noteIndex = 0; noteIndex < notes.size(); noteIndex++) {
			StoredNote note = notes.get(noteIndex);
			List<ActionItem> items = note.actionItems() == null ? List.of() : note.actionItems();
			List<ActionItem> kept = new ArrayList<>();
			for (ActionItem item : items) {
				if (item != null && Boolean.TRUE.equals(item.done())) {
					removed++;
				} else {
					kept.add(item);
				}
			}
			if (kept.size() != items.size()) {
				notes.set(noteIndex, new StoredNote(
						note.id(), note.rawText(), note.summary(), kept,
						note.status(), note.error(), note.createdAt()));
			}
		}
		if (removed > 0) {
			write(new StoredData(notes));
		}
		return removed;
	}

	private StoredData load() {
		if (!Files.exists(file)) {
			return new StoredData(new ArrayList<>());
		}
		try {
			String json = Files.readString(file);
			if (json.isBlank()) {
				return new StoredData(new ArrayList<>());
			}
			StoredData loaded = objectMapper.readValue(json, StoredData.class);
			List<StoredNote> notes = new ArrayList<>();
			if (loaded != null && loaded.notes() != null) {
				notes.addAll(loaded.notes());
			}
			return new StoredData(notes);
		} catch (IOException e) {
			throw new IllegalStateException("Could not read notes from " + file, e);
		} catch (JacksonException e) {
			throw new IllegalStateException("Could not parse notes from " + file, e);
		}
	}

	private void write(StoredData data) {
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			objectMapper.writerWithDefaultPrettyPrinter().writeValue(temp, data);
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			throw new IllegalStateException("Could not save notes to " + file, e);
		} catch (JacksonException e) {
			throw new IllegalStateException("Could not save notes to " + file, e);
		}
	}

	/** Root JSON document: a list of notes with their action items. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record StoredData(List<StoredNote> notes) {

		public StoredData {
			if (notes == null) {
				notes = new ArrayList<>();
			}
		}
	}

	/**
	 * One persisted note. {@code status} is {@code processed} or {@code failed};
	 * raw text is always retained so failures can be retried or inspected later.
	 */
	@JsonIgnoreProperties(ignoreUnknown = true)
	public record StoredNote(
			String id,
			@JsonProperty("raw_text") String rawText,
			String summary,
			@JsonProperty("action_items") List<ActionItem> actionItems,
			String status,
			String error,
			@JsonProperty("created_at") String createdAt) {

		public StoredNote {
			if (actionItems == null) {
				actionItems = List.of();
			}
		}
	}
}
