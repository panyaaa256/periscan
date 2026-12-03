package com.panyaaa256.periscan.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IllegalFormatException;
import java.util.Map;

/**
 * PeriScan's translations on the server, read from the jar in the language
 * the server config names, falling back to English.
 * <p>
 * Players get the text as a translatable component with this text as its
 * fallback: with PeriScan installed it shows in their own language, without
 * it in the server's. Everything else uses {@link #text} or {@link #localize}:
 * Fabric API loads the English of mod language files into the server's
 * language, so the server itself would show those components in English.
 */
public final class ServerLang {
	public static final String DEFAULT_LANGUAGE = "en_us";

	private static Map<String, String> translations = Map.of();

	private ServerLang() {
	}

	/** Loads the language; an unknown one leaves only English. */
	public static void load(String language) {
		Map<String, String> loaded = new HashMap<>(read(DEFAULT_LANGUAGE));
		if (!language.equals(DEFAULT_LANGUAGE)) {
			Map<String, String> chosen = read(language);
			if (chosen.isEmpty()) {
				PeriScan.LOGGER.warn("PeriScan: no translations for the language '{}'; using {}",
						language, DEFAULT_LANGUAGE);
			}
			loaded.putAll(chosen);
		}
		translations = Map.copyOf(loaded);
	}

	/** The format string of the key, or the key itself when it has none. */
	public static String template(String key) {
		return translations.getOrDefault(key, key);
	}

	/** Whether the key has a translation. */
	public static boolean has(String key) {
		return translations.containsKey(key);
	}

	/** The translated, formatted text of the key, as vanilla formats translations. */
	public static String text(String key, Object... args) {
		String template = template(key);
		try {
			return String.format(template, args);
		} catch (IllegalFormatException e) {
			return template;
		}
	}

	/** The key as a component for players; see the class description. */
	public static MutableComponent message(String key, Object... args) {
		return Component.translatableWithFallback(key, template(key), args);
	}

	/**
	 * The component as text in the server's language: this mod's translatable
	 * components, including those among the arguments, are translated here
	 * rather than by the server's language. Other components are kept as is.
	 */
	public static Component localize(Component component) {
		if (component.getContents() instanceof TranslatableContents translatable
				&& translatable.getKey().startsWith(PeriScan.MOD_ID + ".")) {
			Object[] args = translatable.getArgs().clone();
			for (int i = 0; i < args.length; i++) {
				if (args[i] instanceof Component arg) {
					args[i] = localize(arg).getString();
				}
			}
			return Component.literal(text(translatable.getKey(), args)).setStyle(component.getStyle());
		}
		return component;
	}

	private static Map<String, String> read(String language) {
		String path = "/assets/" + PeriScan.MOD_ID + "/lang/" + language + ".json";
		try (InputStream in = ServerLang.class.getResourceAsStream(path)) {
			if (in == null) {
				return Map.of();
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			Map<String, String> map = new HashMap<>();
			for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
				if (entry.getValue().isJsonPrimitive()) {
					map.put(entry.getKey(), entry.getValue().getAsString());
				}
			}
			return map;
		} catch (Exception e) {
			PeriScan.LOGGER.warn("PeriScan: could not read {}: {}", path, e.toString());
			return Map.of();
		}
	}
}
