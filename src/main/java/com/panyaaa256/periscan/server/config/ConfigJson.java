package com.panyaaa256.periscan.server.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Reading the parts of {@code config/periscan-server.json}. A part that cannot
 * be understood is reported and replaced by its default, and keys that are not
 * known are reported, so a misspelt one does not go unnoticed.
 */
public final class ConfigJson {
	private ConfigJson() {
	}

	/**
	 * Reports the keys of the object that are not among the known ones.
	 *
	 * @param where the object's path in the config, or null for the root
	 */
	public static void warnUnknownKeys(JsonObject object, Set<String> known, String where, Consumer<String> warn) {
		for (String key : object.keySet()) {
			if (!known.contains(key)) {
				warn.accept((where == null ? "" : where + ": ") + "unknown key \"" + key + "\"; ignored");
			}
		}
	}

	/** The object under the key, or an empty one when it is missing or not an object. */
	public static JsonObject object(JsonObject root, String key, Consumer<String> warn) {
		JsonElement element = root.get(key);
		if (element == null) {
			return new JsonObject();
		}
		if (!element.isJsonObject()) {
			warn.accept("\"" + key + "\" is not an object; using the defaults");
			return new JsonObject();
		}
		return element.getAsJsonObject();
	}

	/** The whole number under the key, from min to max, or the fallback (also when it is null). */
	public static int integer(JsonObject object, String key, int fallback, int min, int max, String where,
			Consumer<String> warn) {
		Integer value = optionalInteger(object, key, min, max, where, problem -> warn.accept(problem + "; using " + fallback));
		return value == null ? fallback : value;
	}

	/**
	 * The whole number under the key, from min to max, or null when it is
	 * missing, null (not set yet) or not such a number. Only the last is
	 * reported, without saying what is used instead: that is the caller's.
	 */
	public static Integer optionalInteger(JsonObject object, String key, int min, int max, String where,
			Consumer<String> problem) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return null;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
			double value = element.getAsDouble();
			if (value == Math.floor(value) && value >= min && value <= max) {
				return (int) value;
			}
		}
		problem.accept(where + "." + key + " must be a whole number from " + min + " to " + max);
		return null;
	}

	/**
	 * The texts of the array under the key, or the fallback when it is
	 * missing or not an array. Elements that are not texts are reported and
	 * left out, as are empty texts; the others are trimmed.
	 */
	public static List<String> strings(JsonObject object, String key, List<String> fallback, String where,
			Consumer<String> warn) {
		JsonElement element = object.get(key);
		if (element == null) {
			return fallback;
		}
		if (!element.isJsonArray()) {
			warn.accept(where + "." + key + " must be a list of texts; using the default");
			return fallback;
		}
		List<String> values = new ArrayList<>();
		for (JsonElement item : element.getAsJsonArray()) {
			if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
				String value = item.getAsString().trim();
				if (!value.isEmpty()) {
					values.add(value);
				}
			} else {
				warn.accept(where + "." + key + " holds " + item + ", which is not a text; ignored");
			}
		}
		return List.copyOf(values);
	}

	/** The true or false under the key, or the fallback. */
	public static boolean bool(JsonObject object, String key, boolean fallback, String where, Consumer<String> warn) {
		JsonElement element = object.get(key);
		if (element == null) {
			return fallback;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
			return element.getAsBoolean();
		}
		warn.accept(where + "." + key + " must be true or false; using " + fallback);
		return fallback;
	}
}
