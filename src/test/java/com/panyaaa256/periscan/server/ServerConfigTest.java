package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.obsidian.TntBlast;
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
import static org.junit.jupiter.api.Assertions.assertNull;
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
				{"obsidian_prediction": {"enabled": true, "layers_per_pass": 3, "origin_y": -10, "tnt_y": 67}}""",
				warnings).obsidianRisk();
		assertEquals(new ObsidianRiskSettings(true, 3, -10, 67, null), settings);
		assertEquals(76, settings.tntHeight(), "measured from the top of the origin layer");
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theDefaultTntIs75AboveTheOrigin() {
		assertEquals(75, ObsidianRiskSettings.DEFAULT.tntHeight());
	}

	@Test
	void theTntIsNotNeededWhileThePredictionIsOff() {
		List<String> warnings = new ArrayList<>();
		ObsidianRiskSettings settings = parse("""
				{"obsidian_prediction": {"enabled": false, "origin_y": 0}}""", warnings).obsidianRisk();
		assertEquals(new ObsidianRiskSettings(false, 2, 0, 76, null), settings);
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aTntNotSetIsAnErrorOnceThePredictionIsOn() {
		for (String json : List.of("""
				{"obsidian_prediction": {"enabled": true}}""", """
				{"obsidian_prediction": {"enabled": true, "tnt_y": null}}""")) {
			List<String> warnings = new ArrayList<>();
			ObsidianRiskSettings settings = parse(json, warnings).obsidianRisk();
			assertTrue(settings.enabled());
			assertEquals("obsidian_prediction.tnt_y is not set", settings.error(), json);
			assertEquals(List.of("obsidian_prediction.tnt_y is not set;"
					+ " scans that ask for the obsidian prediction are refused until it is fixed"), warnings);
		}
	}

	@Test
	void theTemplateLeavesTheTntToTheAdmin() throws IOException {
		try (InputStream in = ServerConfig.class.getResourceAsStream("/periscan/periscan-server.json")) {
			assertNotNull(in);
			JsonObject root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
					.getAsJsonObject();
			assertTrue(root.getAsJsonObject("obsidian_prediction").get("tnt_y").isJsonNull());
			// Turned on as it is, the prediction is refused until the TNT is set.
			root.getAsJsonObject("obsidian_prediction").addProperty("enabled", true);
			List<String> warnings = new ArrayList<>();
			assertEquals("obsidian_prediction.tnt_y is not set",
					ServerConfig.parse(root, warnings::add).obsidianRisk().error());
		}
	}

	@Test
	void anEmptyTntIsWrong() {
		List<String> warnings = new ArrayList<>();
		ObsidianRiskSettings settings = parse("""
				{"obsidian_prediction": {"enabled": true, "tnt_y": ""}}""", warnings).obsidianRisk();
		assertTrue(settings.error().startsWith("obsidian_prediction.tnt_y must be a whole number"), settings::error);
	}

	@Test
	void theTntMustExplodeBeforeItLands() {
		assertEquals(74, ObsidianRiskSettings.MIN_TNT_HEIGHT);
		List<String> warnings = new ArrayList<>();
		ObsidianRiskSettings lowest = parse("""
				{"obsidian_prediction": {"enabled": true, "origin_y": 63, "tnt_y": 138}}""", warnings).obsidianRisk();
		assertEquals(74, lowest.tntHeight());
		assertNull(lowest.error());
		assertTrue(warnings.isEmpty());

		ObsidianRiskSettings tooLow = parse("""
				{"obsidian_prediction": {"enabled": true, "origin_y": 63, "tnt_y": 137}}""", warnings).obsidianRisk();
		String error = "obsidian_prediction.tnt_y must be a whole number from 138 to 143"
				+ " (74 to 79 blocks above the top of the origin_y layer)";
		assertEquals(error, tooLow.error());
		assertEquals(List.of(error + "; scans that ask for the obsidian prediction are refused until it is fixed"),
				warnings);
	}

	@Test
	void theTntMustBeLowEnoughForItsBlastToReachTheLayers() {
		assertEquals(79, ObsidianRiskSettings.MAX_TNT_HEIGHT);
		assertEquals(0, TntBlast.deepestLayer(TntBlast.explosionHeight(79), 0.0F));
		assertEquals(-1, TntBlast.deepestLayer(TntBlast.explosionHeight(80), 0.0F));
		List<String> warnings = new ArrayList<>();
		assertNull(parse("""
				{"obsidian_prediction": {"enabled": true, "origin_y": 63, "tnt_y": 143}}""", warnings)
				.obsidianRisk().error());
		assertTrue(warnings.isEmpty());
		assertNotNull(parse("""
				{"obsidian_prediction": {"enabled": true, "origin_y": 63, "tnt_y": 144}}""", warnings)
				.obsidianRisk().error());
	}

	@Test
	void theTntHasNoUpperBoundOfItsOwn() {
		// Far above the overworld's build height: the range only follows the origin.
		List<String> warnings = new ArrayList<>();
		ObsidianRiskSettings settings = parse("""
				{"obsidian_prediction": {"enabled": true, "origin_y": 2000, "tnt_y": 2076}}""", warnings)
				.obsidianRisk();
		assertNull(settings.error());
		assertEquals(75, settings.tntHeight());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aWrongTntIsOnlyWarnedAboutWhileThePredictionIsOff() {
		List<String> warnings = new ArrayList<>();
		ObsidianRiskSettings settings = parse("""
				{"obsidian_prediction": {"tnt_y": 0}}""", warnings).obsidianRisk();
		assertEquals(ObsidianRiskSettings.DEFAULT, settings);
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).endsWith("; ignored while the prediction is off"), warnings::toString);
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
