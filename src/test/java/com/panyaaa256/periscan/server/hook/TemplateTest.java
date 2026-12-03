package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TemplateTest {
	private static final Map<String, String> VARS = Map.of("profile", "eater1", "count", "12");

	@Test
	void fillsKnownPlaceholdersAndKeepsUnknownOnes() {
		assertEquals("eater1: 12 {nope} {Profile}", Template.fill("{profile}: {count} {nope} {Profile}", VARS));
	}

	@Test
	void valuesAreInsertedLiterally() {
		assertEquals("a$1\\b {count}", Template.fill("{x}", Map.of("x", "a$1\\b {count}")));
	}

	@Test
	void jsonFillsOnlyStringValues() {
		JsonElement template = JsonParser.parseString("""
				{"{profile}": "{profile}", "n": 3, "b": true, "list": ["{count}", null]}""");
		assertEquals(JsonParser.parseString("""
				{"{profile}": "eater1", "n": 3, "b": true, "list": ["12", null]}"""), Template.fill(template, VARS));
	}

	@Test
	void jsonValuesCannotBreakTheJson() {
		JsonElement filled = Template.fill(JsonParser.parseString("{\"text\": \"{x}\"}"), Map.of("x", "\"}, {\"evil\": 1"));
		assertEquals("\"}, {\"evil\": 1", filled.getAsJsonObject().get("text").getAsString());
		assertEquals(1, filled.getAsJsonObject().size());
	}
}
