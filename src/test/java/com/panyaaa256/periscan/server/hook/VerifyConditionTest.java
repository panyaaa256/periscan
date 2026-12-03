package com.panyaaa256.periscan.server.hook;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerifyConditionTest {
	private static final Map<String, Integer> COUNTS = Map.of("missing", 3, "extra", 0, "wrong", 1, "mismatches", 4);

	@Test
	void singleComparisons() {
		assertTrue(VerifyCondition.parse("extra == 0").test(COUNTS));
		assertFalse(VerifyCondition.parse("missing==0").test(COUNTS));
		assertTrue(VerifyCondition.parse("missing <= 3").test(COUNTS));
		assertTrue(VerifyCondition.parse("missing > 2").test(COUNTS));
		assertFalse(VerifyCondition.parse("wrong != 1").test(COUNTS));
		assertTrue(VerifyCondition.parse("wrong_block >= 0").test(COUNTS));
	}

	@Test
	void allComparisonsMustHold() {
		assertTrue(VerifyCondition.parse("extra == 0 and missing < 5").test(COUNTS));
		assertFalse(VerifyCondition.parse("extra == 0 && missing < 3").test(COUNTS));
	}

	@Test
	void perfectIsNoMismatch() {
		assertFalse(VerifyCondition.PERFECT.test(COUNTS));
		assertTrue(VerifyCondition.PERFECT.test(Map.of("mismatches", 0)));
	}

	@Test
	void badConditionsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> VerifyCondition.parse("extra = 0"));
		assertThrows(IllegalArgumentException.class, () -> VerifyCondition.parse("tnt == 0"));
		assertThrows(IllegalArgumentException.class, () -> VerifyCondition.parse("extra == 0 or missing == 0"));
		assertThrows(IllegalArgumentException.class, () -> VerifyCondition.parse("extra == 99999999999"));
		assertThrows(IllegalArgumentException.class, () -> VerifyCondition.parse(""));
	}
}
