package com.panyaaa256.periscan.server.profile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileSettingsTest {
	private static ProfileSettings parse(String json, List<String> warnings) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		return ProfileSettings.parse(root, warnings::add);
	}

	@Test
	void missingPartsUseTheDefaults() {
		List<String> warnings = new ArrayList<>();
		assertEquals(ProfileSettings.DEFAULT, parse("{}", warnings));
		assertEquals(new ProfileSettings(0, 20, 100), ProfileSettings.DEFAULT);
		assertTrue(warnings.isEmpty());
	}

	@Test
	void readsTheSettings() {
		List<String> warnings = new ArrayList<>();
		assertEquals(new ProfileSettings(1, 0, 5), parse("""
				{"permissions": {"sync": 1}, "profiles": {"expire_after_days": 0, "max_count": 5}}""", warnings));
		assertTrue(warnings.isEmpty());
	}

	@Test
	void badValuesWarnAndUseTheDefaults() {
		List<String> warnings = new ArrayList<>();
		assertEquals(ProfileSettings.DEFAULT, parse("""
				{"permissions": {"sync": 5}, "profiles": {"expire_after_days": 1.5, "max_count": -1}}""", warnings));
		assertEquals(3, warnings.size());
		warnings.clear();
		assertEquals(ProfileSettings.DEFAULT, parse("{\"permissions\": 2}", warnings));
		assertEquals(1, warnings.size());
	}

	@Test
	void unknownKeysAreReported() {
		List<String> warnings = new ArrayList<>();
		parse("""
				{"permission": {}, "permissions": {"manage": 2}, "profiles": {"max_counts": 5}}""", warnings);
		assertEquals(List.of(
				"unknown key \"permission\"; ignored",
				"permissions: unknown key \"manage\"; ignored",
				"profiles: unknown key \"max_counts\"; ignored"), warnings);
	}
}
