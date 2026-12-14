package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.server.profile.ProfileSettings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerConfigTest {
	private static ServerConfig.Settings parse(String json, List<String> warnings) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		return ServerConfig.parse(root, warnings::add);
	}

	@Test
	void missingPartsUseTheDefaults() {
		List<String> warnings = new ArrayList<>();
		ServerConfig.Settings settings = parse("{}", warnings);
		assertEquals(ProfileSettings.DEFAULT, settings.profiles());
		assertEquals(ObsidianRiskSettings.DEFAULT, settings.obsidianRisk());
		assertFalse(ObsidianRiskSettings.DEFAULT.enabled(), "the server turns the prediction on itself");
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theTemplateHoldsTheDefaults() throws IOException {
		try (InputStream in = ServerConfig.class.getResourceAsStream("/periscan/periscan-server.json")) {
			assertNotNull(in);
			List<String> warnings = new ArrayList<>();
			ServerConfig.Settings settings = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), warnings);
			assertEquals(ProfileSettings.DEFAULT, settings.profiles());
			assertEquals(ObsidianRiskSettings.DEFAULT, settings.obsidianRisk());
			assertTrue(warnings.isEmpty(), warnings::toString);
		}
	}

	@Test
	void readsTheObsidianPrediction() {
		List<String> warnings = new ArrayList<>();
		ObsidianRiskSettings settings = parse("""
				{"obsidian_prediction": {"enabled": true, "layers_per_pass": 3, "origin_y": -10, "tnt_y": 71}}""",
				warnings).obsidianRisk();
		assertEquals(new ObsidianRiskSettings(true, 3, -10, 71), settings);
		assertEquals(80, settings.tntHeight(), "measured from the top of the origin layer");
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theDefaultTntIs75AboveTheOrigin() {
		assertEquals(75, ObsidianRiskSettings.DEFAULT.tntHeight());
		List<String> warnings = new ArrayList<>();
		assertEquals(new ObsidianRiskSettings(false, 2, 0, 76), parse("""
				{"obsidian_prediction": {"origin_y": 0}}""", warnings).obsidianRisk());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theTntMustExplodeBeforeItLands() {
		assertEquals(74, ObsidianRiskSettings.MIN_TNT_HEIGHT);
		List<String> warnings = new ArrayList<>();
		assertEquals(74, parse("""
				{"obsidian_prediction": {"origin_y": 63, "tnt_y": 138}}""", warnings).obsidianRisk().tntHeight());
		assertTrue(warnings.isEmpty());
		assertEquals(ObsidianRiskSettings.DEFAULT, parse("""
				{"obsidian_prediction": {"origin_y": 63, "tnt_y": 137}}""", warnings).obsidianRisk());
		assertEquals(List.of("obsidian_prediction.tnt_y must be a whole number from 138 to 448; using 139"), warnings);
	}

	@Test
	void badObsidianValuesWarnAndUseTheDefaults() {
		List<String> warnings = new ArrayList<>();
		assertEquals(ObsidianRiskSettings.DEFAULT, parse("""
				{"obsidian_prediction": {"enabled": "yes", "layers_per_pass": 9, "origin_y": 2.5, "tnt_y": 0}}""",
				warnings).obsidianRisk());
		assertEquals(4, warnings.size());
	}

	@Test
	void unknownKeysAreReported() {
		List<String> warnings = new ArrayList<>();
		parse("""
				{"permission": {}, "obsidian_prediction": {"origin": 63}}""", warnings);
		assertEquals(List.of(
				"unknown key \"permission\"; ignored",
				"obsidian_prediction: unknown key \"origin\"; ignored"), warnings);
	}
}
