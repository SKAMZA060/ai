package com.innoverse.organiser.model;

/**
 * Request body for {@code POST /notes}.
 *
 * @param text raw, untrusted note text; blank/length checks happen in
 *             {@code NoteService} so the controller stays a thin HTTP layer
 */
public record NoteRequest(String text) {
}
