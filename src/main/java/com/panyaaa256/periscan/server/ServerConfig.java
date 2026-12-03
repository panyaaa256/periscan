package com.panyaaa256.periscan.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.SafeFiles;
import com.panyaaa256.periscan.server.hook.HookConfig;
import com.panyaaa256.periscan.server.profile.ProfileSettings;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The server's settings, {@code config/periscan-server.json}: the language of
 * its messages, the webhooks and tasks of the watching (see
 * {@link HookConfig}), and the permissions and expiry of the profiles (see
 * {@link ProfileSettings}). Written by the server's admin; PeriScan only creates it
 * from a template when it is missing, and reads it when the server starts and
 * on {@code /periserver reload}.
 */
public final class ServerConfig {
	private static final String TEMPLATE = "/periscan/periscan-server.json";

	private static String language = ServerLang.DEFAULT_LANGUAGE;
	private static HookConfig hooks = HookConfig.DEFAULT;
	private static ProfileSettings profiles = ProfileSettings.DEFAULT;
	private static boolean loadedOnce;

	private ServerConfig() {
	}

	public static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("periscan-server.json");
	}

	/** The language of the server's messages, e.g. "ja_jp". */
	public static String language() {
		return language;
	}

	/** The watching settings in use. */
	public static HookConfig hooks() {
		return hooks;
	}

	/** The permissions and expiry of the server's profiles. */
	public static ProfileSettings profiles() {
		return profiles;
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
			if (!loadedOnce) {
				// Nothing was loaded yet; make sure the English texts are there.
				ServerLang.load(language);
				loadedOnce = true;
			}
			return new LoadResult(false, List.of());
		}
		JsonElement lang = root.get("language");
		language = lang != null && lang.isJsonPrimitive() ? lang.getAsString() : ServerLang.DEFAULT_LANGUAGE;
		ServerLang.load(language);
		hooks = HookConfig.parse(root, warnings::add);
		profiles = ProfileSettings.parse(root, warnings::add);
		loadedOnce = true;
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
