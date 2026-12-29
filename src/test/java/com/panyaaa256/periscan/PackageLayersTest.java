package com.panyaaa256.periscan;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Pins the package layers of docs/architecture.md: a package only imports
 * packages of the layers below its own, so there are no cycles. A new package
 * needs a layer here and in the document.
 */
class PackageLayersTest {
	private static final String ROOT = "com.panyaaa256.periscan";
	// Lowest first; "" is the root package.
	private static final List<List<String>> LAYERS = List.of(
			List.of("", "compat"),
			List.of("obsidian", "persist"),
			List.of("zone"),
			List.of("network", "config", "integration.iris", "integration.litematica"),
			List.of("scan", "schematic", "server.config"),
			List.of("render", "screen", "mixin", "server.profile"),
			List.of("command", "integration.modmenu", "server", "api"),
			List.of("server.mixin", "entrypoint"));
	private static final Pattern PACKAGE = Pattern.compile("^package " + Pattern.quote(ROOT) + "\\.?([a-z.]*);", Pattern.MULTILINE);
	// The package is what comes before the first name with a capital.
	private static final Pattern IMPORT = Pattern.compile(
			"^import (?:static )?" + Pattern.quote(ROOT) + "\\.((?:[a-z][a-z0-9]*\\.)*)[A-Z]", Pattern.MULTILINE);

	@Test
	void packagesOnlyImportLowerLayers() throws IOException {
		Map<String, Integer> layers = new TreeMap<>();
		for (int i = 0; i < LAYERS.size(); i++) {
			for (String name : LAYERS.get(i)) {
				layers.put(name, i);
			}
		}
		List<String> problems = new ArrayList<>();
		List<Path> files = sources();
		assertFalse(files.isEmpty());
		for (Path file : files) {
			String source = Files.readString(file);
			Matcher declared = PACKAGE.matcher(source);
			String from = declared.find() ? declared.group(1) : null;
			if (from == null || !layers.containsKey(from)) {
				problems.add(file.getFileName() + " is in the package " + from + ", which has no layer");
				continue;
			}
			Matcher imports = IMPORT.matcher(source);
			while (imports.find()) {
				String to = imports.group(1).replaceFirst("\\.$", "");
				if (!to.equals(from) && layers.getOrDefault(to, Integer.MAX_VALUE) >= layers.get(from)) {
					problems.add(file.getFileName() + ": " + from + " imports " + to);
				}
			}
		}
		assertEquals(List.of(), problems);
	}

	/** The sources of the main and client source sets. The tests run in a folder below the project's. */
	private static List<Path> sources() throws IOException {
		Path project = Path.of("").toAbsolutePath();
		while (!Files.exists(project.resolve("stonecutter.properties.toml"))) {
			project = project.getParent();
		}
		List<Path> files = new ArrayList<>();
		for (String sourceSet : List.of("main", "client")) {
			try (Stream<Path> found = Files.walk(project.resolve("src").resolve(sourceSet).resolve("java"))) {
				found.filter(file -> file.toString().endsWith(".java")).forEach(files::add);
			}
		}
		return files;
	}
}
