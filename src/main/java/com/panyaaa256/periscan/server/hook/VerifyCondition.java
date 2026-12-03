package com.panyaaa256.periscan.server.hook;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The "when" of a verify action: comparisons of the verify counts with whole
 * numbers, all of which must hold, e.g. {@code extra == 0 and missing < 5}.
 */
public record VerifyCondition(List<Clause> clauses) {
	/** The counts a condition can compare, as the verify action sets them. */
	public static final Set<String> COUNTS =
			Set.of("missing", "extra", "wrong", "wrong_block", "wrong_state", "mismatches");

	/** Without a "when": the world matches the schematic exactly. */
	public static final VerifyCondition PERFECT = new VerifyCondition(List.of(new Clause("mismatches", "==", 0)));

	private static final Pattern CLAUSE = Pattern.compile("\\s*([a-z_]+)\\s*(==|!=|<=|>=|<|>)\\s*(-?\\d+)\\s*");
	private static final Pattern AND = Pattern.compile("\\s+and\\s+|\\s*&&\\s*");

	public record Clause(String count, String operator, int value) {
		boolean test(int actual) {
			return switch (operator) {
				case "==" -> actual == value;
				case "!=" -> actual != value;
				case "<" -> actual < value;
				case "<=" -> actual <= value;
				case ">" -> actual > value;
				default -> actual >= value;
			};
		}
	}

	/**
	 * Reads a condition.
	 *
	 * @throws IllegalArgumentException with the reason, when it cannot be read
	 */
	public static VerifyCondition parse(String text) {
		List<Clause> clauses = new ArrayList<>();
		for (String part : AND.split(text.strip(), -1)) {
			Matcher matcher = CLAUSE.matcher(part);
			if (!matcher.matches()) {
				throw new IllegalArgumentException("\"" + part.strip() + "\" is not a comparison like extra == 0");
			}
			if (!COUNTS.contains(matcher.group(1))) {
				throw new IllegalArgumentException("unknown count \"" + matcher.group(1) + "\"; the counts are " + String.join(", ", COUNTS.stream().sorted().toList()));
			}
			try {
				clauses.add(new Clause(matcher.group(1), matcher.group(2), Integer.parseInt(matcher.group(3))));
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("\"" + matcher.group(3) + "\" is too large");
			}
		}
		return new VerifyCondition(List.copyOf(clauses));
	}

	/** Whether every comparison holds for the counts (a missing count is 0). */
	public boolean test(Map<String, Integer> counts) {
		for (Clause clause : clauses) {
			if (!clause.test(counts.getOrDefault(clause.count(), 0))) {
				return false;
			}
		}
		return true;
	}
}
