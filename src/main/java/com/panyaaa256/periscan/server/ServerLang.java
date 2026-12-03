package com.panyaaa256.periscan.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * PeriScan's English texts, read from the jar, for the text the server builds
 * itself: the messages of the tasks, sent to webhooks and put into commands.
 * Messages to command senders are translatable components instead (see
 * {@link PeriServerCommand}), which players with PeriScan see in their own
 * language.
 */
public final class ServerLang {
	private static final String PATH = "/assets/" + PeriScan.MOD_ID + "/lang/en_us.json";

	private static Map<String, String> translations;

	private ServerLang() {
	}

	/** The format string of the key, or the key itself when it has none. */
	public static String template(String key) {
		return translations().getOrDefault(key, key);
	}

	/** Whether the key has a text. */
	public static boolean has(String key) {
		return translations().containsKey(key);
	}

	private static synchronized Map<String, String> translations() {
		if (translations == null) {
			translations = read();
		}
		return translations;
	}

	private static Map<String, String> read() {
		try (InputStream in = ServerLang.class.getResourceAsStream(PATH)) {
			if (in == null) {
				PeriScan.LOGGER.warn("PeriScan: {} is missing from the jar", PATH);
				return Map.of();
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			Map<String, String> map = new HashMap<>();
			for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
				if (entry.getValue().isJsonPrimitive()) {
					map.put(entry.getKey(), entry.getValue().getAsString());
				}
			}
			return Map.copyOf(map);
		} catch (Exception e) {
			PeriScan.LOGGER.warn("PeriScan: could not read {}: {}", PATH, e.toString());
			return Map.of();
		}
	}
}
