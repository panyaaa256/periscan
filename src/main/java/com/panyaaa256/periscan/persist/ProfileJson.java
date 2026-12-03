package com.panyaaa256.periscan.persist;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Checks shared by the client's and the server's profile files, which store a
 * profile's area with the same fields.
 */
public final class ProfileJson {
	private ProfileJson() {
	}

	/**
	 * A profile needs its four chunk coordinates, inside the world (see
	 * {@link PeriProfile#MAX_CHUNK_COORD}), and its dimension; the commands rely
	 * on them. createdAt is informational and may be missing or null, but
	 * otherwise must be a string, or reading the profile would fail.
	 */
	public static boolean isValidProfile(JsonElement element) {
		if (!element.isJsonObject()) {
			return false;
		}
		JsonObject profile = element.getAsJsonObject();
		for (String field : new String[] { "minX", "minZ", "maxX", "maxZ" }) {
			if (!isChunkCoord(profile.get(field))) {
				return false;
			}
		}
		return isString(profile.get("dimension")) && isOptionalString(profile.get("createdAt"));
	}

	/** Whether the element is missing, null or a string. */
	public static boolean isOptionalString(JsonElement element) {
		return element == null || element.isJsonNull() || isString(element);
	}

	/** Whether the element is a JSON string (not null, a number or an object). */
	public static boolean isString(JsonElement element) {
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
	}

	private static boolean isChunkCoord(JsonElement element) {
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return false;
		}
		double value = element.getAsDouble();
		return value == Math.floor(value)
				&& value >= -PeriProfile.MAX_CHUNK_COORD && value <= PeriProfile.MAX_CHUNK_COORD;
	}
}
