package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WebhookTest {
	private static final URI URL = URI.create("https://example.com/hook");
	private static final Map<String, String> VARS = Map.of("title", "TNT stopped", "message", "eater1: \"no\" TNT",
			"profile", "eater1", "timestamp", "2026-12-03T00:00:00Z");

	@Test
	void noBodyIsTheDiscordEmbed() {
		Webhook.Request request = new Webhook("d", URL, Map.of(), null).request(VARS);
		assertEquals("application/json", request.contentType());
		JsonObject embed = JsonParser.parseString(request.body()).getAsJsonObject()
				.getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals("TNT stopped", embed.get("title").getAsString());
		assertEquals("eater1: \"no\" TNT", embed.get("description").getAsString());
		assertEquals("eater1", embed.getAsJsonObject("footer").get("text").getAsString());
	}

	@Test
	void jsonBodyIsFilled() {
		Webhook.Request request = new Webhook("s", URL, Map.of(),
				JsonParser.parseString("{\"text\": \"[{profile}] {message}\"}")).request(VARS);
		assertEquals("application/json", request.contentType());
		assertEquals("[eater1] eater1: \"no\" TNT",
				JsonParser.parseString(request.body()).getAsJsonObject().get("text").getAsString());
	}

	@Test
	void stringBodyIsPlainText() {
		Webhook.Request request = new Webhook("n", URL, Map.of(), new JsonPrimitive("{message}")).request(VARS);
		assertEquals("text/plain; charset=utf-8", request.contentType());
		assertEquals("eater1: \"no\" TNT", request.body());
	}
}
