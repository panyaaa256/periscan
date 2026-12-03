package com.panyaaa256.periscan.persist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.panyaaa256.periscan.PeriScan;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The on-disk format of one world's profiles: reading (including migration of
 * the pre-profile formats and recovery from broken files) and writing. Knows
 * nothing about which world is current; see {@link ProfileStore}.
 */
final class ProfileFile {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	// Version of the file format, written as "version". Files of 0.3.0 and
	// earlier have none and are version 1. Bump it when the format changes, so
	// older PeriScan versions leave newer files alone.
	static final int FORMAT_VERSION = 1;
	// Longest readable part of a world file name; the hash keeps it unique anyway.
	private static final int MAX_READABLE_NAME_LENGTH = 48;
	// Legacy single-region files never stored a dimension: they were overworld only.
	private static final String LEGACY_DIMENSION = "minecraft:overworld";

	record SavedProfile(int minX, int minZ, int maxX, int maxZ, String dimension, String createdAt) {

		static SavedProfile of(PeriProfile profile) {
			return new SavedProfile(profile.minX(), profile.minZ(), profile.maxX(), profile.maxZ(),
					profile.dimension(), profile.createdAt());
		}

		PeriProfile toProfile(String name) {
			return new PeriProfile(name, minX, minZ, maxX, maxZ, dimension, createdAt);
		}
	}

	private record LegacyRegion(int x1, int z1, int x2, int z2) {
	}

	/** One world's profiles (in insertion order) and the last-scanned marker. */
	static final class Data {
		final LinkedHashMap<String, SavedProfile> profiles = new LinkedHashMap<>();
		// Entries of the file that are not valid profiles (only possible through
		// hand edits), kept as they were and written back, so saving other
		// changes does not drop them.
		final LinkedHashMap<String, JsonElement> invalid = new LinkedHashMap<>();
		String lastScanned;
		// False when the file on disk could not be read nor backed up (saving
		// would overwrite the user's profiles with this empty data), or was
		// written by a newer PeriScan (saving would drop what it added).
		boolean writable = true;

		/** Adds or replaces the profile; it also replaces an invalid entry of the same name. */
		void put(String name, SavedProfile profile) {
			invalid.remove(name);
			profiles.put(name, profile);
		}

		boolean isEmpty() {
			return profiles.isEmpty() && invalid.isEmpty();
		}

		/** Removes the profile; the last-scanned marker is cleared if it pointed there. */
		boolean remove(String name) {
			if (profiles.remove(name) == null) {
				return false;
			}
			if (name.equals(lastScanned)) {
				lastScanned = null;
			}
			return true;
		}

		/** Whether the last-scanned profile still exists (so it can be offered for reload). */
		boolean hasLastScannedProfile() {
			return lastScanned != null && profiles.containsKey(lastScanned);
		}
	}

	private ProfileFile() {
	}

	/** Characters allowed in world file names; everything else becomes '_'. */
	static String sanitize(String name) {
		return name.replaceAll("[^a-zA-Z0-9._-]", "_");
	}

	/**
	 * The file name (without extension) for a world: a readable part plus a hash
	 * of the whole key. sanitize alone maps different names to the same file
	 * (every Japanese name of the same length becomes the same run of '_').
	 */
	static String fileName(String prefix, String key) {
		String readable = sanitize(key);
		if (readable.length() > MAX_READABLE_NAME_LENGTH) {
			readable = readable.substring(0, MAX_READABLE_NAME_LENGTH);
		}
		return prefix + readable + "-" + shortHash(key);
	}

	/** File name (without extension) used up to 0.3.0, where names that sanitize alike shared a file. */
	static String legacyFileName(String prefix, String key) {
		return prefix + sanitize(key);
	}

	private static String shortHash(String key) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 4);
		} catch (NoSuchAlgorithmException e) {
			// Every Java platform must provide SHA-256.
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Reads the file; when it does not exist yet, copies the data of the file
	 * the world used up to 0.3.0 into it (the old file is kept, as other worlds
	 * whose names collided may still need it).
	 */
	static Data read(Path file, Path legacyFile, LocalDate today) {
		if (Files.exists(file) || !Files.exists(legacyFile)) {
			return read(file, today);
		}
		Data data = read(legacyFile, today);
		if (!data.isEmpty() && write(file, data)) {
			PeriScan.LOGGER.info("PeriScan: copied the profiles of {} to {}", legacyFile, file);
		}
		return data;
	}

	/**
	 * Reads the file; a missing file is empty data. Legacy formats are converted
	 * and written back (migrated profiles are dated {@code today}). An unreadable
	 * file is moved aside to {@code <name>.broken} so the next save does not
	 * overwrite it; if even that fails, the returned data is not writable. A
	 * file of a newer format is never moved nor written; what this version can
	 * read of it is returned.
	 */
	static Data read(Path file, LocalDate today) {
		if (!Files.exists(file)) {
			return new Data();
		}
		try {
			JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
			if (root.has("profiles") || isNewerFormat(root)) {
				return fromJson(file, root);
			}
			Data data = migrateLegacy(root, today);
			write(file, data);
			return data;
		} catch (Exception e) {
			return recoverFromBrokenFile(file, e);
		}
	}

	/**
	 * Writes the data atomically (see {@link SafeFiles#writeAtomically}); does
	 * nothing for non-writable data. Failures are logged; persistence is best
	 * effort and highlighting keeps working.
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
			PeriScan.LOGGER.warn("PeriScan: could not save profiles to {}: {}", file, e.toString());
			return false;
		}
	}

	/** The format version of a file; files of 0.3.0 and earlier have none and are version 1. */
	private static int version(JsonObject root) {
		return root.has("version") ? root.get("version").getAsInt() : 1;
	}

	private static boolean isNewerFormat(JsonObject root) {
		return version(root) > FORMAT_VERSION;
	}

	private static Data fromJson(Path file, JsonObject root) {
		Data data = new Data();
		int version = version(root);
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
		// Not an object: throws, so read() treats the file as broken.
		for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("profiles").entrySet()) {
			if (ProfileJson.isValidProfile(entry.getValue())) {
				data.profiles.put(entry.getKey(), GSON.fromJson(entry.getValue(), SavedProfile.class));
			} else {
				data.invalid.put(entry.getKey(), entry.getValue());
				PeriScan.LOGGER.warn("PeriScan: skipping invalid profile '{}' of {}; "
						+ "it is kept in the file as it is until it is fixed: {}", entry.getKey(), file, entry.getValue());
			}
		}
		JsonElement lastScanned = root.get("lastScanned");
		if (ProfileJson.isString(lastScanned)) {
			data.lastScanned = lastScanned.getAsString();
		} else if (!ProfileJson.isOptionalString(lastScanned)) {
			// Only possible through hand edits; the marker is only a hint for
			// /peri scan reload, so it is dropped rather than the whole file.
			PeriScan.LOGGER.warn("PeriScan: ignoring invalid lastScanned of {}: {}", file, lastScanned);
		}
		return data;
	}

	private static JsonObject toJson(Data data) {
		JsonObject root = new JsonObject();
		root.addProperty("version", FORMAT_VERSION);
		JsonObject profiles = new JsonObject();
		data.profiles.forEach((name, p) -> profiles.add(name, GSON.toJsonTree(p)));
		data.invalid.forEach(profiles::add);
		root.add("profiles", profiles);
		if (data.lastScanned != null) {
			root.addProperty("lastScanned", data.lastScanned);
		}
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

	private static Data migrateLegacy(JsonObject root, LocalDate today) {
		Data data = new Data();
		if (root.has("x1")) {
			// Oldest format: a single region, implicitly the overworld.
			addLegacy(data, LEGACY_DIMENSION, GSON.fromJson(root, LegacyRegion.class), today);
			return data;
		}
		// One region per dimension, keyed by dimension id.
		for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
			addLegacy(data, entry.getKey(), GSON.fromJson(entry.getValue(), LegacyRegion.class), today);
		}
		return data;
	}

	private static void addLegacy(Data data, String dimension, LegacyRegion region, LocalDate today) {
		// Name migrated profiles after the dimension path ("overworld", "the_nether").
		String name = dimension.contains(":") ? dimension.substring(dimension.indexOf(':') + 1) : dimension;
		data.profiles.put(name, new SavedProfile(
				Math.min(region.x1, region.x2), Math.min(region.z1, region.z2),
				Math.max(region.x1, region.x2), Math.max(region.z1, region.z2),
				dimension, today.toString()));
		if (data.lastScanned == null) {
			data.lastScanned = name;
		}
	}
}
