package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/**
 * Infrastructure test for the eval harness: golden files must parse, reference an
 * existing sample, and contain at least one expectation. It runs without an API key.
 */
class GoldenFilesTest {

	@Test
	void goldenFilesLoadAndReferenceExistingSamples() throws Exception {
		ObjectMapper mapper = new ObjectMapper();
		List<Path> goldenFiles;
		try (Stream<Path> stream = Files.list(Path.of("src/test/resources/golden"))) {
			goldenFiles = stream
					.filter(path -> path.toString().endsWith(".json"))
					.sorted()
					.toList();
		}

		assertFalse(goldenFiles.isEmpty());
		for (Path goldenFile : goldenFiles) {
			EvalLiveTest.Golden golden = mapper.readValue(goldenFile.toFile(), EvalLiveTest.Golden.class);

			assertNotNull(golden.sampleFile, goldenFile + " is missing sampleFile");
			assertTrue(Files.exists(Path.of("samples", golden.sampleFile)),
					"Missing sample for " + goldenFile + ": " + golden.sampleFile);
			assertNotNull(golden.minimumMatchRate, goldenFile + " is missing minimumMatchRate");
			assertFalse(golden.expectedActionItems.isEmpty(),
					goldenFile + " has no expectedActionItems");
			for (EvalLiveTest.Expected expected : golden.expectedActionItems) {
				assertNotNull(expected.task, goldenFile + " contains an expected item without a task");
			}
		}
	}
}
