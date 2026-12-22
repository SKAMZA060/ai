package com.innoverse.organiser.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

@Component
public class NoteStore {

	private final Path file;
	private final ObjectMapper objectMapper = new ObjectMapper();

	public NoteStore(@Value("${organiser.storage.file:data/notes.json}") String filePath) {
		this.file = Path.of(filePath);
	}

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

	public synchronized List<StoredNote> readAll() {
		return List.copyOf(load().notes());
	}

	public synchronized Optional<StoredNote> find(String noteId) {
		return load().notes().stream()
				.filter(note -> noteId.equals(note.id()))
				.findFirst();
	}

	public synchronized Optional<ActionItem> findAction(String actionId) {
		return load().notes().stream()
				.filter(note -> note.actionItems() != null)
				.flatMap(note -> note.actionItems().stream())
				.filter(item -> item != null && actionId.equals(item.id()))
				.findFirst();
	}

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
							item.id(), item.task(), item.owner(), item.dueDate(), item.priority(), done);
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
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, data);
		} catch (IOException e) {
			throw new IllegalStateException("Could not save notes to " + file, e);
		} catch (JacksonException e) {
			throw new IllegalStateException("Could not save notes to " + file, e);
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record StoredData(List<StoredNote> notes) {

		public StoredData {
			if (notes == null) {
				notes = new ArrayList<>();
			}
		}
	}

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
