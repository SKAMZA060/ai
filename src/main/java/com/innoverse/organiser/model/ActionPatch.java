package com.innoverse.organiser.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Request body for {@code PATCH /actions/{id}}.
 *
 * <p>{@code done} is a boxed {@link Boolean} on purpose: {@code null} means the
 * client omitted the field, while {@code false} is a deliberate request to reopen
 * the item. The service rejects a missing field with HTTP 400 instead of treating
 * it as false.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActionPatch(Boolean done) {
}
