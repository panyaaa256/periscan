package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fills {name} placeholders of the task messages, commands and webhook
 * bodies. Unknown placeholders are left as they are, so a typo shows up in
 * the output instead of vanishing.
 */
public final class Template {
	private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_]+)}");

	private Template() {
	}

	public static String fill(String template, Map<String, String> vars) {
		Matcher matcher = PLACEHOLDER.matcher(template);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			String value = vars.get(matcher.group(1));
			matcher.appendReplacement(out, Matcher.quoteReplacement(value != null ? value : matcher.group()));
		}
		matcher.appendTail(out);
		return out.toString();
	}

	/**
	 * A copy of the JSON with the placeholders of every string value filled.
	 * Keys, numbers and booleans are kept; the values are filled in as strings,
	 * so they cannot break the JSON.
	 */
	public static JsonElement fill(JsonElement template, Map<String, String> vars) {
		if (template.isJsonObject()) {
			JsonObject out = new JsonObject();
			for (Map.Entry<String, JsonElement> entry : template.getAsJsonObject().entrySet()) {
				out.add(entry.getKey(), fill(entry.getValue(), vars));
			}
			return out;
		}
		if (template.isJsonArray()) {
			JsonArray out = new JsonArray();
			for (JsonElement element : template.getAsJsonArray()) {
				out.add(fill(element, vars));
			}
			return out;
		}
		if (template.isJsonPrimitive() && template.getAsJsonPrimitive().isString()) {
			return new JsonPrimitive(fill(template.getAsString(), vars));
		}
		return template.deepCopy();
	}
}
