package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.network.TranslatableMessage;
import com.panyaaa256.periscan.obsidian.TntBlast;
import com.panyaaa256.periscan.server.profile.ProfileSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerConfigTest {
	private static final String OFF = """
			{"obsidian_prediction": {"enabled": false, "tnt_y": null}}""";
	private static final String ON = """
			{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 139}}""";

	@TempDir
	Path dir;

	// Each write gets its own modification time, so the test does not depend on the file system's clock resolution.
	private long writes;

	private Path write(String json) throws IOException {
		Path file = dir.resolve("periscan-server.json");
		Files.writeString(file, json);
		Files.setLastModifiedTime(file, FileTime.fromMillis(1_000_000L + 10_000L * ++writes));
		return file;
	}

	private static ServerConfig.Settings parse(String json, List<String> warnings) {
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		return ServerConfig.parse(root, warnings::add);
	}

	private static ObsidianPredictionConfig prediction(String json, List<String> warnings) {
		return parse(json, warnings).obsidianPrediction();
	}

	private static String error(ObsidianPredictionConfig config) {
		return assertInstanceOf(ObsidianPredictionConfig.Invalid.class, config).error();
	}

	private static TranslatableMessage reason(ObsidianPredictionConfig config) {
		return assertInstanceOf(ObsidianPredictionConfig.Invalid.class, config).reason();
	}

	@Test
	void missingPartsUseTheDefaults() {
		List<String> warnings = new ArrayList<>();
		ServerConfig.Settings settings = parse("{}", warnings);
		assertEquals(ProfileSettings.DEFAULT, settings.profiles());
		assertEquals(ObsidianPredictionConfig.OFF, settings.obsidianPrediction(),
				"the server turns the prediction on itself");
		assertEquals(EaterLayers.DEFAULT, settings.eaterLayers());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theTemplateHoldsTheDefaults() throws IOException {
		try (InputStream in = ServerConfig.class.getResourceAsStream("/periscan/periscan-server.json")) {
			assertNotNull(in);
			List<String> warnings = new ArrayList<>();
			ServerConfig.Settings settings = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), warnings);
			assertEquals(ProfileSettings.DEFAULT, settings.profiles());
			assertEquals(ObsidianPredictionConfig.OFF, settings.obsidianPrediction());
			assertEquals(EaterLayers.DEFAULT, settings.eaterLayers());
			assertEquals(SharedScanConfig.DEFAULT, settings.sharedScan());
			assertTrue(warnings.isEmpty(), warnings::toString);
		}
	}

	@Test
	void readsTheObsidianPrediction() {
		List<String> warnings = new ArrayList<>();
		ObsidianPredictionConfig config = prediction("""
				{"obsidian_prediction": {"enabled": true, "layers_per_pass": 3, "sweeper_y": -10, "tnt_y": 67}}""",
				warnings);
		ObsidianPredictionConfig.On on = assertInstanceOf(ObsidianPredictionConfig.On.class, config);
		assertEquals(new ObsidianPredictionConfig.On(3, -10, 67), on);
		assertEquals(76, on.tntHeight(), "measured from the top of the sweeper_y layer");
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theDefaultsAreTwoLayersFromY63() {
		List<String> warnings = new ArrayList<>();
		assertEquals(new ObsidianPredictionConfig.On(2, 63, 139), prediction("""
				{"obsidian_prediction": {"enabled": true, "tnt_y": 139}}""", warnings));
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theTntIsNotNeededWhileThePredictionIsOff() {
		List<String> warnings = new ArrayList<>();
		assertEquals(ObsidianPredictionConfig.OFF, prediction("""
				{"obsidian_prediction": {"enabled": false, "sweeper_y": 0}}""", warnings));
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aTntNotSetIsAnErrorOnceThePredictionIsOn() {
		for (String json : List.of("""
				{"obsidian_prediction": {"enabled": true}}""", """
				{"obsidian_prediction": {"enabled": true, "tnt_y": null}}""")) {
			List<String> warnings = new ArrayList<>();
			ObsidianPredictionConfig config = prediction(json, warnings);
			assertEquals("obsidian_prediction.tnt_y is not set", error(config), json);
			assertEquals(TranslatableMessage.of("periscan.msg.obsidian_risk.tnt_y_not_set"), reason(config));
			assertEquals(List.of("obsidian_prediction.tnt_y is not set;"
					+ " scans go on without the obsidian prediction until it is fixed"), warnings);
		}
	}

	@Test
	void theTemplateLeavesTheTntToTheAdmin() throws IOException {
		try (InputStream in = ServerConfig.class.getResourceAsStream("/periscan/periscan-server.json")) {
			assertNotNull(in);
			JsonObject root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
					.getAsJsonObject();
			assertTrue(root.getAsJsonObject("obsidian_prediction").get("tnt_y").isJsonNull());
			// Turned on as it is, the prediction is invalid until the TNT is set.
			root.getAsJsonObject("obsidian_prediction").addProperty("enabled", true);
			List<String> warnings = new ArrayList<>();
			assertEquals("obsidian_prediction.tnt_y is not set",
					error(ServerConfig.parse(root, warnings::add).obsidianPrediction()));
		}
	}

	@Test
	void anEmptyTntIsWrong() {
		List<String> warnings = new ArrayList<>();
		String error = error(prediction("""
				{"obsidian_prediction": {"enabled": true, "tnt_y": ""}}""", warnings));
		assertTrue(error.startsWith("obsidian_prediction.tnt_y must be a whole number"), error);
	}

	@Test
	void theTntMustExplodeBeforeItLands() {
		assertEquals(74, ObsidianPredictionConfig.MIN_TNT_HEIGHT);
		List<String> warnings = new ArrayList<>();
		ObsidianPredictionConfig lowest = prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 138}}""", warnings);
		assertEquals(74, assertInstanceOf(ObsidianPredictionConfig.On.class, lowest).tntHeight());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aTntUpToFiveBlocksTooLowIsOnlyWarnedAbout() {
		List<String> warnings = new ArrayList<>();
		ObsidianPredictionConfig low = prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 133}}""", warnings);
		assertEquals(69, assertInstanceOf(ObsidianPredictionConfig.On.class, low).tntHeight());
		assertEquals(List.of("obsidian_prediction.tnt_y is 69 blocks above the top of the sweeper_y layer, below 74:"
				+ " the TNT lands before it explodes, so it is taken as exploding where it lands"), warnings);
	}

	@Test
	void aTntMoreThanFiveBlocksTooLowIsWrong() {
		List<String> warnings = new ArrayList<>();
		ObsidianPredictionConfig tooLow = prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 132}}""", warnings);
		String error = "obsidian_prediction.tnt_y must be a whole number from 133 to 148"
				+ " (69 to 84 blocks above the top of the sweeper_y layer)";
		assertEquals(error, error(tooLow));
		assertEquals(TranslatableMessage.of("periscan.msg.obsidian_risk.tnt_y_out_of_range", 133, 148, 69, 84),
				reason(tooLow), "the players are told the same, in their language");
		assertEquals(List.of(error + "; scans go on without the obsidian prediction until it is fixed"),
				warnings);
	}

	@Test
	void theTntMustBeLowEnoughForItsBlastToReachTheLayers() {
		assertEquals(79, ObsidianPredictionConfig.MAX_TNT_HEIGHT);
		assertEquals(0, TntBlast.deepestLayer(TntBlast.explosionHeight(79), 0.0F));
		assertEquals(-1, TntBlast.deepestLayer(TntBlast.explosionHeight(80), 0.0F));
		List<String> warnings = new ArrayList<>();
		assertInstanceOf(ObsidianPredictionConfig.On.class, prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 143}}""", warnings));
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aTntUpToFiveBlocksTooHighIsOnlyWarnedAbout() {
		List<String> warnings = new ArrayList<>();
		ObsidianPredictionConfig high = prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 148}}""", warnings);
		assertEquals(84, assertInstanceOf(ObsidianPredictionConfig.On.class, high).tntHeight());
		assertEquals(List.of("obsidian_prediction.tnt_y is 84 blocks above the top of the sweeper_y layer, above 79:"
				+ " the blast reaches none of the layers, so it is taken as breaking no blocks"), warnings);

		error(prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 63, "tnt_y": 149}}""", new ArrayList<>()));
	}

	@Test
	void theTntHasNoUpperBoundOfItsOwn() {
		// Far above the overworld's build height: the range only follows sweeper_y.
		List<String> warnings = new ArrayList<>();
		ObsidianPredictionConfig config = prediction("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 2000, "tnt_y": 2076}}""", warnings);
		assertEquals(75, assertInstanceOf(ObsidianPredictionConfig.On.class, config).tntHeight());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aWrongTntIsOnlyWarnedAboutWhileThePredictionIsOff() {
		List<String> warnings = new ArrayList<>();
		assertEquals(ObsidianPredictionConfig.OFF, prediction("""
				{"obsidian_prediction": {"tnt_y": 0}}""", warnings));
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).endsWith("; ignored while the prediction is off"), warnings::toString);
	}

	@Test
	void badObsidianValuesWarnAndUseTheDefaults() {
		List<String> warnings = new ArrayList<>();
		assertEquals(ObsidianPredictionConfig.OFF, prediction("""
				{"obsidian_prediction": {"enabled": "yes", "layers_per_pass": 9, "sweeper_y": 2.5, "tnt_y": 0}}""",
				warnings));
		assertEquals(4, warnings.size());
	}

	@Test
	void badEaterValuesUseTheDefaultsWhileTheTntIsSet() {
		List<String> warnings = new ArrayList<>();
		assertEquals(new ObsidianPredictionConfig.On(2, 63, 139), prediction("""
				{"obsidian_prediction": {"enabled": true, "layers_per_pass": 0, "sweeper_y": "high", "tnt_y": 139}}""",
				warnings));
		assertEquals(2, warnings.size());
	}

	@Test
	void theEaterIsTheOneThePredictionIsFor() {
		List<String> warnings = new ArrayList<>();
		ServerConfig.Settings settings = parse("""
				{"obsidian_prediction": {"enabled": true, "layers_per_pass": 3, "sweeper_y": -10, "tnt_y": 67}}""",
				warnings);
		assertEquals(new ObsidianPredictionConfig.On(3, -10, 67), settings.obsidianPrediction());
		assertEquals(new EaterLayers(-10, 3), settings.eaterLayers());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theEaterIsReadWhileThePredictionIsOff() {
		List<String> warnings = new ArrayList<>();
		ServerConfig.Settings settings = parse("""
				{"obsidian_prediction": {"enabled": false, "layers_per_pass": 3, "sweeper_y": -10, "tnt_y": null}}""",
				warnings);
		assertEquals(ObsidianPredictionConfig.OFF, settings.obsidianPrediction());
		assertEquals(new EaterLayers(-10, 3), settings.eaterLayers());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void theEaterIsReadWhileThePredictionIsInvalid() {
		List<String> warnings = new ArrayList<>();
		ServerConfig.Settings settings = parse("""
				{"obsidian_prediction": {"enabled": true, "layers_per_pass": 4, "sweeper_y": 100}}""", warnings);
		assertEquals("obsidian_prediction.tnt_y is not set", error(settings.obsidianPrediction()));
		assertEquals(new EaterLayers(100, 4), settings.eaterLayers());
		assertEquals(List.of("obsidian_prediction.tnt_y is not set;"
				+ " scans go on without the obsidian prediction until it is fixed"), warnings);
	}

	@Test
	void theEaterLeftOutIsTwoLayersFromY63() {
		assertEquals(new EaterLayers(63, 2), EaterLayers.DEFAULT);
		for (String json : List.of("{}", """
				{"obsidian_prediction": {}}""", """
				{"obsidian_prediction": {"enabled": false, "sweeper_y": null}}""")) {
			List<String> warnings = new ArrayList<>();
			assertEquals(EaterLayers.DEFAULT, parse(json, warnings).eaterLayers(), json);
			assertTrue(warnings.isEmpty(), warnings::toString);
		}
		List<String> warnings = new ArrayList<>();
		assertEquals(new EaterLayers(0, 2), parse("""
				{"obsidian_prediction": {"sweeper_y": 0}}""", warnings).eaterLayers(), "each value on its own");
		assertTrue(warnings.isEmpty());
	}

	@Test
	void aBadEaterValueIsWarnedOfOnce() {
		List<String> warnings = new ArrayList<>();
		ServerConfig.Settings settings = parse("""
				{"obsidian_prediction": {"layers_per_pass": 9, "sweeper_y": 10}}""", warnings);
		assertEquals(new EaterLayers(10, 2), settings.eaterLayers());
		assertEquals(List.of("obsidian_prediction.layers_per_pass must be a whole number from 1 to 8; using 2"),
				warnings);

		warnings.clear();
		settings = parse("""
				{"obsidian_prediction": {"enabled": true, "sweeper_y": 2.5, "tnt_y": 139}}""", warnings);
		assertEquals(new EaterLayers(63, 2), settings.eaterLayers());
		assertEquals(new ObsidianPredictionConfig.On(2, 63, 139), settings.obsidianPrediction());
		assertEquals(List.of("obsidian_prediction.sweeper_y must be a whole number from -2032 to 2031; using 63"),
				warnings);

		warnings.clear();
		settings = parse("""
				{"obsidian_prediction": 63}""", warnings);
		assertEquals(EaterLayers.DEFAULT, settings.eaterLayers());
		assertEquals(List.of("\"obsidian_prediction\" is not an object; using the defaults"), warnings);
	}

	@Test
	void aLoadWarnsOfABadEaterValueOnce() throws IOException {
		ServerConfig.LoadResult result = ServerConfig.load(write("""
				{"obsidian_prediction": {"layers_per_pass": 0, "sweeper_y": -10}}"""));
		assertEquals(new EaterLayers(-10, 2), ServerConfig.current().eaterLayers());
		assertEquals(List.of("obsidian_prediction.layers_per_pass must be a whole number from 1 to 8; using 2"),
				result.warnings());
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

	@Test
	void noProfileIsSharedByDefault() {
		List<String> warnings = new ArrayList<>();
		SharedScanConfig config = parse("{}", warnings).sharedScan();
		assertEquals(SharedScanConfig.DEFAULT, config);
		assertEquals(List.of(), config.profiles());
		assertEquals(List.of("#periscan:unblastable"), config.blocks(), "the players' default eater zone's blocks, but kelp");
		assertTrue(config.waterlogged());
		assertTrue(warnings.isEmpty());
	}

	@Test
	void readsTheSharedScan() {
		List<String> warnings = new ArrayList<>();
		SharedScanConfig config = parse("""
				{"shared_scan": {"profiles": ["peri1", "peri.2", "peri1"],
				"blocks": [" minecraft:obsidian ", "#minecraft:logs", ""], "waterlogged": false}}""",
				warnings).sharedScan();
		assertEquals(new SharedScanConfig(List.of("peri1", "peri.2"), List.of("minecraft:obsidian", "#minecraft:logs"),
				false), config, "repeats and empty entries are dropped");
		assertTrue(warnings.isEmpty(), warnings::toString);
	}

	@Test
	void sharedNamesThatCannotBeProfileNamesAreLeftOut() {
		List<String> warnings = new ArrayList<>();
		SharedScanConfig config = parse("""
				{"shared_scan": {"profiles": ["peri 1", "peri2", 3]}}""", warnings).sharedScan();
		assertEquals(List.of("peri2"), config.profiles());
		assertEquals(List.of(
				"shared_scan.profiles holds 3, which is not a text; ignored",
				"shared_scan.profiles holds \"peri 1\", which cannot be a profile name; ignored"), warnings);
	}

	@Test
	void aSharedListThatIsNotAListUsesTheDefault() {
		List<String> warnings = new ArrayList<>();
		SharedScanConfig config = parse("""
				{"shared_scan": {"blocks": "minecraft:obsidian", "waterlogged": "no", "blocs": []}}""", warnings).sharedScan();
		assertEquals(SharedScanConfig.DEFAULT, config);
		assertEquals(List.of(
				"shared_scan: unknown key \"blocs\"; ignored",
				"shared_scan.blocks must be a list of texts; using the default",
				"shared_scan.waterlogged must be true or false; using true"), warnings);
	}

	@Test
	void anEditedFileIsReadAgainAtTheNextUse() throws IOException {
		ServerConfig.load(write(OFF));
		assertEquals(ObsidianPredictionConfig.OFF, ServerConfig.current().obsidianPrediction());

		Path file = write(ON);
		assertTrue(ServerConfig.refresh(file));
		assertInstanceOf(ObsidianPredictionConfig.On.class, ServerConfig.current().obsidianPrediction());
	}

	@Test
	void anUnchangedFileIsNotReadAgain() throws IOException {
		Path file = write(ON);
		ServerConfig.load(file);
		assertFalse(ServerConfig.refresh(file));
	}

	@Test
	void aBrokenFileKeepsTheSettingsAndIsNotTriedAgainUntilItChanges() throws IOException {
		ServerConfig.load(write(ON));

		Path file = write("{\"obsidian_prediction\": {");
		assertTrue(ServerConfig.refresh(file));
		assertInstanceOf(ObsidianPredictionConfig.On.class, ServerConfig.current().obsidianPrediction(),
				"an unreadable file keeps the settings in use");
		assertFalse(ServerConfig.refresh(file), "the same broken file is reported once");

		write(OFF);
		assertTrue(ServerConfig.refresh(file));
		assertEquals(ObsidianPredictionConfig.OFF, ServerConfig.current().obsidianPrediction());
	}
}
