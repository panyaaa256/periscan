package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.SafeFiles;
import com.panyaaa256.periscan.server.profile.ProfileSettings;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The server's settings, {@code config/periscan-server.json}: the permissions
 * and expiry of the profiles (see {@link ProfileSettings}) and the obsidian
 * prediction (see {@link ObsidianPredictionConfig}). Written by the
 * server's admin; PeriScan only creates it from a template when it is
 * missing, and reads it when the server starts and when an addon asks (see
 * {@link com.panyaaa256.periscan.api.PeriScanServer#reloadConfig}).
 */
public final class ServerConfig {
	private static final String TEMPLATE = "/periscan/periscan-server.json";

	private static final Set<String> ROOT_KEYS = Set.of("permissions", "profiles", ObsidianPredictionConfig.KEY);

	private static ProfileSettings profiles = ProfileSettings.DEFAULT;
	private static ObsidianPredictionConfig obsidianPrediction = ObsidianPredictionConfig.OFF;

	private ServerConfig() {
	}

	public static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("periscan-server.json");
	}

	/** The permissions and expiry of the server's profiles. */
	public static ProfileSettings profiles() {
		return profiles;
	}

	/** The obsidian prediction: whether the server works it out, and for which eater. */
	public static ObsidianPredictionConfig obsidianPrediction() {
		return obsidianPrediction;
	}

	/** The settings of a config file. */
	record Settings(ProfileSettings profiles, ObsidianPredictionConfig obsidianPrediction) {
	}

	/**
	 * Reads the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	static Settings parse(JsonObject root, Consumer<String> warn) {
		ConfigJson.warnUnknownKeys(root, ROOT_KEYS, null, warn);
		return new Settings(ProfileSettings.parse(root, warn), ObsidianPredictionConfig.parse(root, warn));
	}

	/** The outcome of a load: whether the file was read, and what was skipped in it. */
	public record LoadResult(boolean read, List<String> warnings) {
	}

	/**
	 * Reads the file and applies it, creating it from the template first when
	 * it is missing. An unreadable file keeps the settings in use; the parts
	 * of a readable file that cannot be understood are skipped.
	 */
	public static LoadResult load() {
		Path file = file();
		createFromTemplate(file);
		List<String> warnings = new ArrayList<>();
		JsonObject root;
		try {
			root = Files.exists(file) ? JsonParser.parseString(Files.readString(file)).getAsJsonObject() : new JsonObject();
		} catch (Exception e) {
			PeriScan.LOGGER.warn("PeriScan: could not read {}; keeping the current settings: {}", file, e.toString());
			return new LoadResult(false, List.of());
		}
		Settings settings = parse(root, warnings::add);
		profiles = settings.profiles();
		obsidianPrediction = settings.obsidianPrediction();
		for (String warning : warnings) {
			PeriScan.LOGGER.warn("PeriScan: {}: {}", file.getFileName(), warning);
		}
		return new LoadResult(true, List.copyOf(warnings));
	}

	private static void createFromTemplate(Path file) {
		if (Files.exists(file)) {
			return;
		}
		try (InputStream in = ServerConfig.class.getResourceAsStream(TEMPLATE)) {
			if (in == null) {
				return;
			}
			if (SafeFiles.createAtomically(file, new String(in.readAllBytes(), StandardCharsets.UTF_8))) {
				PeriScan.LOGGER.info("PeriScan: created {} from the template", file);
			}
		} catch (IOException e) {
			PeriScan.LOGGER.warn("PeriScan: could not create {}: {}", file, e.toString());
		}
	}
}
