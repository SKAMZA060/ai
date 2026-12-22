package com.innoverse.organiser.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.innoverse.organiser.model.NoteRequest;
import com.innoverse.organiser.service.NoteService;

@RestController
@RequestMapping("/notes")
public class NoteController {

	private final NoteService noteService;

	public NoteController(NoteService noteService) {
		this.noteService = noteService;
	}

	@GetMapping
	public List<NoteService.NoteSummary> listNotes() {
		return noteService.listNotes();
	}

	@GetMapping("/{id}")
	public ResponseEntity<?> getNote(@PathVariable String id) {
		return noteService.findNote(id)
				.<ResponseEntity<?>>map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "Note not found")));
	}

	@PostMapping
	public ResponseEntity<?> createNote(@RequestBody NoteRequest request) {
		try {
			return ResponseEntity.ok(noteService.process(request));
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
		} catch (NoteService.NoteProcessingException e) {
			Map<String, Object> body = new LinkedHashMap<>();
			body.put("error", e.getMessage());
			body.put("note_id", e.getNoteId());
			return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(body);
		}
	}
}
