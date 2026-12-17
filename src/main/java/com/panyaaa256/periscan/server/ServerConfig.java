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
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The server's settings, {@code config/periscan-server.json}: the permissions
 * and expiry of the profiles (see {@link ProfileSettings}), the obsidian
 * prediction and the layers of the eater it is for (see
 * {@link ObsidianPredictionConfig} and {@link EaterLayers}), and the shared
 * scans (see {@link SharedScanConfig}). Written by the
 * server's admin; PeriScan only creates it from a template when it is
 * missing. It reads the file when the server starts and when an addon asks
 * (see {@link com.panyaaa256.periscan.api.PeriScanServer#reloadConfig}), and
 * again whenever a setting is used after the file changed, so an edit applies
 * from the next use without a restart. What already runs, such as a scan,
 * keeps the settings it started with.
 */
public final class ServerConfig {
	private static final String TEMPLATE = "/periscan/periscan-server.json";

	private static final Set<String> ROOT_KEYS = Set.of("permissions", "profiles", ObsidianPredictionConfig.KEY,
			SharedScanConfig.KEY);

	private static ProfileSettings profiles = ProfileSettings.DEFAULT;
	private static ObsidianPredictionConfig obsidianPrediction = ObsidianPredictionConfig.OFF;
	private static EaterLayers eaterLayers = EaterLayers.DEFAULT;
	private static SharedScanConfig sharedScan = SharedScanConfig.DEFAULT;
	// The file as it was when last read, readable or not; null before the first load.
	private static FileStamp loaded;

	private ServerConfig() {
	}

	public static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("periscan-server.json");
	}

	/** The permissions and expiry of the server's profiles, read again first if the file changed. */
	public static ProfileSettings profiles() {
		refresh(file());
		return profiles;
	}

	/** The obsidian prediction (whether the server works it out, and for which eater), read again first if the file changed. */
	public static ObsidianPredictionConfig obsidianPrediction() {
		refresh(file());
		return obsidianPrediction;
	}

	/**
	 * The layers of the eater the obsidian prediction is for (from which Y, and
	 * how many a pass), whether or not the prediction is on, read again first if
	 * the file changed.
	 */
	public static EaterLayers eaterLayers() {
		refresh(file());
		return eaterLayers;
	}

	/** The shared scans (which profiles the server keeps scanned, and for which blocks), read again first if the file changed. */
	public static SharedScanConfig sharedScan() {
		refresh(file());
		return sharedScan;
	}

	/** The settings of a config file. */
	record Settings(ProfileSettings profiles, ObsidianPredictionConfig obsidianPrediction, EaterLayers eaterLayers,
			SharedScanConfig sharedScan) {
	}

	/** The settings in use, as last read, without reading the file again. */
	static Settings current() {
		return new Settings(profiles, obsidianPrediction, eaterLayers, sharedScan);
	}

	/**
	 * Reads the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	static Settings parse(JsonObject root, Consumer<String> warn) {
		ConfigJson.warnUnknownKeys(root, ROOT_KEYS, null, warn);
		ProfileSettings profiles = ProfileSettings.parse(root, warn);
		ObsidianPredictionConfig obsidianPrediction = ObsidianPredictionConfig.parse(root, warn);
		// Read again for the eater's layers alone, kept whether or not the prediction is on,
		// without warning: the prediction's parse has warned of the values it skipped.
		Consumer<String> warned = problem -> {
		};
		EaterLayers eaterLayers = EaterLayers.parse(ConfigJson.object(root, ObsidianPredictionConfig.KEY, warned),
				warned);
		return new Settings(profiles, obsidianPrediction, eaterLayers, SharedScanConfig.parse(root, warn));
	}

	/** The outcome of a load: whether the file was read, and what was skipped in it. */
	public record LoadResult(boolean read, List<String> warnings) {
	}

	/**
	 * The modification time and size of the file, to tell whether it changed
	 * since it was read; {@link #MISSING} when there is no file.
	 */
	record FileStamp(long modifiedMillis, long size) {
		static final FileStamp MISSING = new FileStamp(-1, -1);

		static FileStamp of(Path file) {
			try {
				BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
				return new FileStamp(attributes.lastModifiedTime().toMillis(), attributes.size());
			} catch (IOException e) {
				return MISSING;
			}
		}
	}

	/**
	 * Reads the file again if it changed since it was last read, or was never
	 * read. A file that could not be read is not tried again until it changes,
	 * so a broken file is reported once, not at every use.
	 *
	 * @return whether the file was read again
	 */
	static boolean refresh(Path file) {
		if (Objects.equals(loaded, FileStamp.of(file))) {
			return false;
		}
		load(file);
		return true;
	}

	/**
	 * Reads the file and applies it, creating it from the template first when
	 * it is missing, whether or not it changed. An unreadable file keeps the
	 * settings in use; the parts of a readable file that cannot be understood
	 * are skipped.
	 */
	public static LoadResult load() {
		return load(file());
	}

	static LoadResult load(Path file) {
		createFromTemplate(file);
		// Taken before reading: a change made while the file is read is read again at the next use.
		loaded = FileStamp.of(file);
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
		eaterLayers = settings.eaterLayers();
		sharedScan = settings.sharedScan();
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
