package com.panyaaa256.periscan.server.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.persist.ProfileJson;
import com.panyaaa256.periscan.persist.SafeFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The on-disk format of the server's profiles, {@code <world>/periscan/profiles.json}:
 * the area fields of the client's profile files, plus the server-only watch
 * flag, schematic and the day the profile was last used. Knows nothing about which world is loaded; see
 * {@link ServerProfileStore}.
 */
final class ServerProfileFile {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	// Version of the file format, written as "version". Bump it when the format
	// changes, so older PeriScan versions leave newer files alone.
	static final int FORMAT_VERSION = 1;

	/** One profile as written to the file; schematic is left out when unset. */
	record SavedProfile(int minX, int minZ, int maxX, int maxZ, String dimension, String createdAt,
			boolean watch, String schematic, String lastUsed) {

		static SavedProfile of(ServerProfile profile) {
			PeriProfile area = profile.area();
			return new SavedProfile(area.minX(), area.minZ(), area.maxX(), area.maxZ(),
					area.dimension(), area.createdAt(), profile.watch(), profile.schematic(),
					profile.lastUsed().toString());
		}

		/** A missing or unreadable lastUsed counts as today, so no profile expires by surprise. */
		ServerProfile toProfile(String name, LocalDate today) {
			LocalDate used = today;
			if (lastUsed != null) {
				try {
					used = LocalDate.parse(lastUsed);
				} catch (DateTimeParseException e) {
					PeriScan.LOGGER.warn("PeriScan: server profile '{}' has an invalid lastUsed '{}'; using today",
							name, lastUsed);
				}
			}
			return new ServerProfile(new PeriProfile(name, minX, minZ, maxX, maxZ, dimension, createdAt),
					watch, schematic, used);
		}
	}

	/** The profiles of one world, in insertion order. */
	static final class Data {
		final LinkedHashMap<String, ServerProfile> profiles = new LinkedHashMap<>();
		// Entries of the file that are not valid profiles (only possible through
		// hand edits), kept as they were and written back, so saving other
		// changes does not drop them.
		final LinkedHashMap<String, JsonElement> invalid = new LinkedHashMap<>();
		// False when the file on disk could not be read nor backed up (saving
		// would overwrite the profiles with this empty data), or was written by
		// a newer PeriScan (saving would drop what it added).
		boolean writable = true;

		/** Adds or replaces the profile; it also replaces an invalid entry of the same name. */
		void put(ServerProfile profile) {
			invalid.remove(profile.name());
			profiles.put(profile.name(), profile);
		}
	}

	private ServerProfileFile() {
	}

	/**
	 * Reads the file; a missing file is empty data. An unreadable file, or one
	 * of this format without a "profiles" object, is moved aside to
	 * {@code <name>.broken} so the next save does not overwrite it; if even that
	 * fails, the returned data is not writable. A file of a newer format is
	 * never moved nor written; what this version can read of it is returned.
	 */
	static Data read(Path file, LocalDate today) {
		if (!Files.exists(file)) {
			return new Data();
		}
		try {
			return fromJson(file, JsonParser.parseString(Files.readString(file)).getAsJsonObject(), today);
		} catch (Exception e) {
			return recoverFromBrokenFile(file, e);
		}
	}

	/**
	 * Writes the data atomically; does nothing for non-writable data.
	 *
	 * @return whether the data is now on disk
	 */
	static boolean write(Path file, Data data) {
		if (!data.writable) {
			return false;
		}
		try {
			SafeFiles.writeAtomically(file, GSON.toJson(toJson(data)));
			return true;
		} catch (IOException e) {
			PeriScan.LOGGER.warn("PeriScan: could not save the server profiles to {}: {}", file, e.toString());
			return false;
		}
	}

	private static Data fromJson(Path file, JsonObject root, LocalDate today) {
		Data data = new Data();
		int version = root.has("version") ? root.get("version").getAsInt() : FORMAT_VERSION;
		if (version > FORMAT_VERSION) {
			data.writable = false;
			PeriScan.LOGGER.warn("PeriScan: {} was written by a newer PeriScan (format {}); "
					+ "profile changes will not be saved", file, version);
			JsonElement profiles = root.get("profiles");
			if (profiles == null || !profiles.isJsonObject()) {
				// The newer format may keep its profiles differently. The file
				// is not broken, so it is left as it is.
				return data;
			}
		}
		// Missing or not an object: throws, so read() treats the file as broken.
		for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("profiles").entrySet()) {
			if (ServerProfile.isValidName(entry.getKey()) && isValid(entry.getValue())) {
				SavedProfile saved = GSON.fromJson(entry.getValue(), SavedProfile.class);
				data.profiles.put(entry.getKey(), saved.toProfile(entry.getKey(), today));
			} else {
				data.invalid.put(entry.getKey(), entry.getValue());
				PeriScan.LOGGER.warn("PeriScan: skipping invalid server profile '{}' of {}; "
						+ "it is kept in the file as it is until it is fixed: {}",
						entry.getKey(), file, entry.getValue());
			}
		}
		return data;
	}

	/**
	 * The area checks of the client's files; watch and schematic, when present,
	 * must have their types, and the schematic the characters of a name (see
	 * {@link ServerProfile#isValidName}).
	 */
	private static boolean isValid(JsonElement element) {
		if (!ProfileJson.isValidProfile(element)) {
			return false;
		}
		JsonObject profile = element.getAsJsonObject();
		JsonElement watch = profile.get("watch");
		if (watch != null && !(watch.isJsonPrimitive() && watch.getAsJsonPrimitive().isBoolean())) {
			return false;
		}
		JsonElement lastUsed = profile.get("lastUsed");
		if (lastUsed != null && !lastUsed.isJsonNull() && !ProfileJson.isString(lastUsed)) {
			return false;
		}
		JsonElement schematic = profile.get("schematic");
		return ProfileJson.isOptionalString(schematic)
				&& (!ProfileJson.isString(schematic) || ServerProfile.isValidName(schematic.getAsString()));
	}

	private static JsonObject toJson(Data data) {
		JsonObject root = new JsonObject();
		root.addProperty("version", FORMAT_VERSION);
		JsonObject profiles = new JsonObject();
		// Gson leaves out null fields, so an unset schematic is not written.
		data.profiles.forEach((name, p) -> profiles.add(name, GSON.toJsonTree(SavedProfile.of(p))));
		data.invalid.forEach(profiles::add);
		root.add("profiles", profiles);
		return root;
	}

	private static Data recoverFromBrokenFile(Path file, Exception cause) {
		Data data = new Data();
		try {
			Path backup = SafeFiles.moveAsideAsBroken(file);
			PeriScan.LOGGER.warn("PeriScan: could not read {}, moved it to {}: {}", file, backup, cause.toString());
		} catch (IOException e) {
			data.writable = false;
			PeriScan.LOGGER.error("PeriScan: could not read {} and could not back it up; "
					+ "profile changes will not be saved: {}", file, cause.toString());
		}
		return data;
	}
}
