package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileFile.Data;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerProfileFileTest {
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
	private static final ServerProfile EATER = new ServerProfile(
			new PeriProfile("eater1", -20, -20, 19, 19, "minecraft:overworld", "2026-12-03"), true, "eater1_start",
			LocalDate.of(2026, 12, 2));
	private static final ServerProfile NETHER = new ServerProfile(
			new PeriProfile("nether", 0, 0, 3, 3, "minecraft:the_nether", "2026-12-01"), false, null,
			LocalDate.of(2026, 11, 1));

	@TempDir
	Path dir;

	private Path file() {
		return dir.resolve("periscan").resolve("profiles.json");
	}

	private Path writeRaw(String json) throws IOException {
		Files.createDirectories(file().getParent());
		Files.writeString(file(), json);
		return file();
	}

	@Test
	void missingFileIsEmptyAndNotCreated() {
		Data data = ServerProfileFile.read(file(), TODAY);
		assertTrue(data.profiles.isEmpty());
		assertTrue(data.writable);
		assertFalse(Files.exists(file()));
	}

	@Test
	void roundTripKeepsOrderWatchAndSchematic() {
		Data data = new Data();
		data.profiles.put(NETHER.name(), NETHER);
		data.profiles.put(EATER.name(), EATER);
		assertTrue(ServerProfileFile.write(file(), data));

		Data read = ServerProfileFile.read(file(), TODAY);
		assertEquals(List.of("nether", "eater1"), List.copyOf(read.profiles.keySet()));
		assertEquals(EATER, read.profiles.get("eater1"));
		assertEquals(NETHER, read.profiles.get("nether"));
	}

	@Test
	void unsetSchematicIsNotWritten() throws IOException {
		Data data = new Data();
		data.profiles.put(NETHER.name(), NETHER);
		ServerProfileFile.write(file(), data);
		assertFalse(Files.readString(file()).contains("schematic"));
	}

	@Test
	void missingWatchAndSchematicReadAsOffAndNone() throws IOException {
		writeRaw("""
				{"version": 1, "profiles": {"a": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1,
				"dimension": "minecraft:overworld"}}}""");
		ServerProfile profile = ServerProfileFile.read(file(), TODAY).profiles.get("a");
		assertFalse(profile.watch());
		assertNull(profile.schematic());
		// Files without lastUsed (or a broken one) start counting today.
		assertEquals(TODAY, profile.lastUsed());
	}

	@Test
	void expiryKeepsWatchedAndSchematicProfiles() {
		ServerProfile old = NETHER.withLastUsed(TODAY.minusDays(20));
		assertTrue(old.expired(TODAY, 20));
		assertFalse(old.withLastUsed(TODAY.minusDays(19)).expired(TODAY, 20));
		assertFalse(old.withWatch(true).expired(TODAY, 20));
		assertFalse(old.withSchematic("start").expired(TODAY, 20));
		assertFalse(old.expired(TODAY, 0));
	}

	@Test
	void invalidProfilesAreSkippedAndWrittenBackWithOtherChanges() throws IOException {
		writeRaw("""
				{"version": 1, "profiles": {
				"ok": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld"},
				"noDimension": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1},
				"badWatch": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld", "watch": "yes"},
				"badSchematic": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld", "schematic": 3},
				"badCreatedAt": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld", "createdAt": {}},
				"badLastUsed": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld", "lastUsed": 5},
				"spacedSchematic": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld", "schematic": "a run op me"},
				"bad name": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1, "dimension": "minecraft:overworld"}
				}}""");
		Data data = ServerProfileFile.read(file(), TODAY);
		assertEquals(List.of("ok"), List.copyOf(data.profiles.keySet()));
		List<String> invalid = List.of(
				"noDimension", "badWatch", "badSchematic", "badCreatedAt", "badLastUsed", "spacedSchematic", "bad name");
		assertEquals(invalid, List.copyOf(data.invalid.keySet()));
		assertTrue(data.writable);

		data.put(EATER);
		assertTrue(ServerProfileFile.write(file(), data));
		Data read = ServerProfileFile.read(file(), TODAY);
		assertEquals(List.of("ok", "eater1"), List.copyOf(read.profiles.keySet()));
		assertEquals(data.invalid, read.invalid);
	}

	@Test
	void addingAProfileReplacesAnInvalidEntryOfTheSameName() throws IOException {
		writeRaw("""
				{"version": 1, "profiles": {"eater1": {"minX": 0}}}""");
		Data data = ServerProfileFile.read(file(), TODAY);
		data.put(EATER);
		ServerProfileFile.write(file(), data);

		Data read = ServerProfileFile.read(file(), TODAY);
		assertEquals(EATER, read.profiles.get("eater1"));
		assertTrue(read.invalid.isEmpty());
	}

	@Test
	void validFileIsWritable() throws IOException {
		writeRaw("""
				{"version": 1, "profiles": {"a": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1,
				"dimension": "minecraft:overworld"}}}""");
		assertTrue(ServerProfileFile.read(file(), TODAY).writable);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"version\": 1}",
			"{\"version\": 1, \"profiles\": []}",
			"{\"version\": 1, \"profiles\": \"a\"}",
			"{\"version\": 1, \"profiles\": null}",
	})
	void fileWithoutProfilesObjectIsMovedAside(String json) throws IOException {
		writeRaw(json);
		Data data = ServerProfileFile.read(file(), TODAY);
		assertTrue(data.profiles.isEmpty());
		assertTrue(data.writable);
		assertFalse(Files.exists(file()));
		assertEquals(json, Files.readString(file().resolveSibling("profiles.json.broken")));
	}

	@Test
	void brokenFileIsMovedAside() throws IOException {
		writeRaw("{not json");
		Data data = ServerProfileFile.read(file(), TODAY);
		assertTrue(data.profiles.isEmpty());
		assertTrue(data.writable);
		assertFalse(Files.exists(file()));
		assertTrue(Files.exists(file().resolveSibling("profiles.json.broken")));
	}

	@Test
	void newerFormatIsReadButNotWritten() throws IOException {
		String json = """
				{"version": 99, "profiles": {"a": {"minX": 0, "minZ": 0, "maxX": 1, "maxZ": 1,
				"dimension": "minecraft:overworld"}}}""";
		writeRaw(json);
		Data data = ServerProfileFile.read(file(), TODAY);
		assertFalse(data.writable);
		assertEquals(List.of("a"), List.copyOf(data.profiles.keySet()));
		assertFalse(ServerProfileFile.write(file(), data));
		assertEquals(json, Files.readString(file()));
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"version\": 99}",
			"{\"version\": 99, \"profiles\": []}",
	})
	void newerFormatWithoutProfilesObjectIsLeftAlone(String json) throws IOException {
		writeRaw(json);
		Data data = ServerProfileFile.read(file(), TODAY);
		assertTrue(data.profiles.isEmpty());
		assertFalse(data.writable);
		assertEquals(json, Files.readString(file()));
		assertFalse(Files.exists(file().resolveSibling("profiles.json.broken")));
	}
}
