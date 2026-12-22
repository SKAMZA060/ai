package com.innoverse.organiser;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.innoverse.organiser.model.NoteRequest;
import com.innoverse.organiser.model.NoteResponse;
import com.innoverse.organiser.service.LlmClient;
import com.innoverse.organiser.service.NoteService;
import com.innoverse.organiser.store.NoteStore;

class SampleNotesLiveTest {

	@TempDir
	Path tempDir;

	@Test
	void processesAllSampleNotes() throws Exception {
		String key = System.getenv("DEEPSEEK_API_KEY");
		assumeTrue(key != null && !key.isBlank(), "Set DEEPSEEK_API_KEY to run the sample notes test.");

		LlmClient client = new LlmClient(key, System.getenv().getOrDefault("DEEPSEEK_MODEL", "deepseek-flash"));
		NoteStore store = new NoteStore(tempDir.resolve("notes.json").toString());
		NoteService service = new NoteService(client, store);

		List<Path> samples;
		try (var files = Files.list(Path.of("samples"))) {
			samples = files.sorted().toList();
		}
		assertTrue(samples.size() >= 3, "Expected at least 3 sample notes in samples/");

		for (Path sample : samples) {
			String text = Files.readString(sample);
			NoteResponse response = service.process(new NoteRequest(text));

			assertNotNull(response.id());
			assertNotNull(response.summary());
			assertFalse(response.summary().isBlank());
			assertNotNull(response.actionItems());
			System.out.println(sample.getFileName() + " -> " + response.summary()
					+ " (" + response.actionItems().size() + " actions)");
		}
	}
}
