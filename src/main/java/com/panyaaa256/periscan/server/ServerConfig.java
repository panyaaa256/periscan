package com.panyaaa256.periscan.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The server's settings, {@code config/periscan-server.json}. Written by hand
 * by the server's admin; PeriScan only reads it, when the server starts and on
 * {@code /periserver reload}.
 */
public final class ServerConfig {
	private static String language = ServerLang.DEFAULT_LANGUAGE;

	private ServerConfig() {
	}

	public static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("periscan-server.json");
	}

	/** The language of the server's messages, e.g. "ja_jp". */
	public static String language() {
		return language;
	}

	/**
	 * Reads the file and applies it. A missing file means the defaults; an
	 * unreadable one keeps the settings in use.
	 *
	 * @return whether the file could be read (or does not exist)
	 */
	public static boolean load() {
		Path file = file();
		if (!Files.exists(file)) {
			apply(ServerLang.DEFAULT_LANGUAGE);
			return true;
		}
		try {
			JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
			JsonElement lang = root.get("language");
			apply(lang != null && lang.isJsonPrimitive() ? lang.getAsString() : ServerLang.DEFAULT_LANGUAGE);
			return true;
		} catch (Exception e) {
			PeriScan.LOGGER.warn("PeriScan: could not read {}; keeping the current settings: {}", file, e.toString());
			if (language.equals(ServerLang.DEFAULT_LANGUAGE)) {
				// Nothing was loaded yet; make sure the English texts are there.
				ServerLang.load(language);
			}
			return false;
		}
	}

	private static void apply(String newLanguage) {
		language = newLanguage;
		ServerLang.load(newLanguage);
	}
}
