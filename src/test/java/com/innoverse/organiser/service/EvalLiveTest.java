package com.innoverse.organiser.service;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import com.innoverse.organiser.model.ActionItem;
import com.innoverse.organiser.model.NoteRequest;
import com.innoverse.organiser.model.NoteResponse;

import tools.jackson.databind.ObjectMapper;

/**
 * Opt-in live extraction scoreboard.
 *
 * <p>Runs the real DeepSeek model against the three samples in {@code samples/} and
 * compares the result with hand-authored golden expectations in
 * {@code src/test/resources/golden/}. Tagged {@code eval}, so it is excluded from a
 * normal {@code ./mvnw test} run and enabled with {@code ./mvnw test -Peval} when a
 * DeepSeek key is configured.
 *
 * <p>This is a scoreboard, not a build gate: LLM output is non-deterministic. The
 * matching heuristic intentionally uses exact/substring/2-token fuzzy matching for
 * tasks, because exact matching would fail whenever the model rephrases a task.
 * Owner, date, and priority checks are exact.
 */
@SpringBootTest(properties = "organiser.storage.path=target/eval-notes.json")
@Tag("eval")
class EvalLiveTest {

	@Autowired
	NoteService service;

	@Value("${DEEPSEEK_API_KEY:${deepseek.api.key:}}")
	private String configuredKey;

	private final ObjectMapper mapper = new ObjectMapper();

	/**
	 * Golden file schema. Fields are optional per expected item: an omitted field is
	 * not asserted (honest confidence rather than forcing a guess).
	 */
	public static class Golden {
		public String sampleFile;
		public Double minimumMatchRate = 0.75;
		public List<Expected> expectedActionItems = List.of();
	}

	public static class Expected {
		public String task;
		public String owner;
		public String dueDate;
		public String priority;
	}

	@Test
	void runEval() throws Exception {
		assumeTrue(hasDeepSeekKey(), "Set deepseek.api.key (or DEEPSEEK_API_KEY) to run the live eval.");

		Files.deleteIfExists(Path.of("target", "eval-notes.json"));
		Path goldenDir = Path.of("src/test/resources/golden");
		List<Path> goldenFiles;
		try (Stream<Path> stream = Files.list(goldenDir)) {
			goldenFiles = stream
					.filter(path -> path.toString().endsWith(".json"))
					.sorted()
					.toList();
		}

		StringBuilder report = new StringBuilder("=== Live eval report ===\n\n");
		int pass = 0;
		int total = 0;

		for (Path goldenFile : goldenFiles) {
			Golden golden = mapper.readValue(goldenFile.toFile(), Golden.class);
			String text = Files.readString(Path.of("samples", golden.sampleFile));
			NoteResponse response = service.process(new NoteRequest(text));

			int matched = 0;
			int ownerHits = 0;
			int ownerTotal = 0;
			int dateHits = 0;
			int dateTotal = 0;
			int priorityHits = 0;
			int priorityTotal = 0;
			Set<ActionItem> consumed = new HashSet<>();

			for (Expected expected : golden.expectedActionItems) {
				ActionItem actual = findMatch(expected.task, response.actionItems(), consumed);
				if (actual == null) {
					continue;
				}
				consumed.add(actual);
				matched++;
				if (expected.owner != null) {
					ownerTotal++;
					if (expected.owner.equalsIgnoreCase(actual.owner())) {
						ownerHits++;
					}
				}
				if (expected.dueDate != null) {
					dateTotal++;
					if (expected.dueDate.equals(actual.dueDate())) {
						dateHits++;
					}
				}
				if (expected.priority != null) {
					priorityTotal++;
					if (expected.priority.equalsIgnoreCase(actual.priority())) {
						priorityHits++;
					}
				}
			}

			double rate = (double) matched / golden.expectedActionItems.size();
			double minimumRate = golden.minimumMatchRate == null ? 0.75 : golden.minimumMatchRate;
			boolean passed = rate >= minimumRate;
			if (passed) {
				pass++;
			}
			total++;

			report.append(String.format("""
					Sample: %s
					  Expected actions: %d | Matched: %d | Rate: %.0f%% (min %.0f%%)
					  Owner:    %d/%d
					  Due date: %d/%d
					  Priority: %d/%d
					  Validator warnings: %d
					  Status: %s

					""",
					golden.sampleFile, golden.expectedActionItems.size(), matched,
					rate * 100, minimumRate * 100,
					ownerHits, ownerTotal, dateHits, dateTotal,
					priorityHits, priorityTotal, response.warnings().size(),
					passed ? "PASS" : "FAIL"));
		}

		report.append("=== Summary ===\n")
				.append("Samples passed: ").append(pass).append("/").append(total).append("\n");

		System.out.println(report);
		Files.createDirectories(Path.of("target"));
		Files.writeString(Path.of("target", "eval-report.txt"), report.toString());
	}

	private boolean hasDeepSeekKey() {
		String envKey = System.getenv("DEEPSEEK_API_KEY");
		return (configuredKey != null && !configuredKey.isBlank() && !configuredKey.startsWith("${"))
				|| (envKey != null && !envKey.isBlank());
	}

	private ActionItem findMatch(String expectedTask, List<ActionItem> items, Set<ActionItem> consumed) {
		for (ActionItem item : items) {
			if (consumed.contains(item)) {
				continue;
			}
			if (taskMatches(expectedTask, item.task())) {
				return item;
			}
		}
		return null;
	}

	/**
	 * Fuzzy task match: exact, substring, or >=2 shared content tokens.
	 * Exact comparison alone is too brittle because the LLM rephrases.
	 */
	private static final Set<String> STOP = Set.of(
			"a", "an", "the", "to", "of", "on", "in", "for", "with", "by", "about", "from", "at",
			"and", "or", "is", "are", "was", "were", "be", "been", "being", "have", "has", "had",
			"do", "does", "did", "will", "would", "could", "should", "may", "might", "must", "can",
			"that", "this", "these", "those", "it", "its", "as", "up", "down", "out", "over",
			"i", "we", "you", "he", "she", "they", "them", "my", "our", "your", "their");

	private boolean taskMatches(String expected, String actual) {
		if (expected == null || actual == null) {
			return false;
		}
		String e = norm(expected);
		String a = norm(actual);
		if (e.equals(a) || e.contains(a) || a.contains(e)) {
			return true;
		}
		Set<String> expectedTokens = content(e);
		Set<String> actualTokens = content(a);
		expectedTokens.retainAll(actualTokens);
		return expectedTokens.size() >= 2;
	}

	private static String norm(String value) {
		return value.toLowerCase()
				.replaceAll("[^a-z0-9 ]", " ")
				.replaceAll("\\s+", " ")
				.trim();
	}

	private static Set<String> content(String value) {
		return Arrays.stream(value.split("\\s+"))
				.filter(token -> !token.isEmpty() && !STOP.contains(token))
				.collect(Collectors.toSet());
	}
}
