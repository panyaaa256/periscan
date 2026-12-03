package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HookConfigTest {
	private final List<String> warnings = new ArrayList<>();

	private HookConfig parse(String json) {
		return HookConfig.parse(JsonParser.parseString(json).getAsJsonObject(), warnings::add);
	}

	@Test
	void theTemplateParsesWithoutWarnings() throws Exception {
		try (InputStream in = HookConfig.class.getResourceAsStream("/periscan/periscan-server.json")) {
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			HookConfig config = HookConfig.parse(root, warnings::add);
			assertEquals(List.of(), warnings);
			assertTrue(config.enabled());
			assertEquals(600, config.tntStoppedTicks());
			assertNull(config.webhooks().get("discord").url());
			assertEquals(List.of(new Action.Log(null)), config.actions(Scene.TNT_STOPPED));
		}
	}

	@Test
	void anEmptyConfigIsTheDefault() {
		assertEquals(HookConfig.DEFAULT, parse("{}"));
		assertEquals(List.of(), warnings);
	}

	@Test
	void readsWebhooksActionsAndOptions() {
		HookConfig config = parse("""
				{"enabled": false,
				 "webhooks": {"d": {"url": "https://example.com/x"},
				              "n": {"url": "https://ntfy.sh/t", "body": "{message}", "headers": {"Title": "PeriScan"}}},
				 "tasks": {
				   "tnt_stopped": {"after_ticks": 900, "actions": [
				     {"log": {}, "message": "hello {profile}"},
				     {"command": "/player bot use once"},
				     {"webhook": "d"}]},
				   "obsidian_appeared": {"merge_distance": 2, "settle_ticks": 80, "max_wait_ticks": 400,
				                         "remember_ticks": 0, "actions": [{"webhook": "n", "message": "periscan.task.x"}]}}}""");
		assertEquals(List.of(), warnings);
		assertFalse(config.enabled());
		assertEquals(URI.create("https://example.com/x"), config.webhooks().get("d").url());
		assertEquals("PeriScan", config.webhooks().get("n").headers().get("Title"));
		assertEquals(900, config.tntStoppedTicks());
		assertEquals(List.of(new Action.Log("hello {profile}"), new Action.Command("player bot use once"),
				new Action.SendWebhook("d", null)), config.actions(Scene.TNT_STOPPED));
		assertEquals(new ObsidianClusters.Settings(2, 80, 400, 0), config.obsidian());
		assertEquals(List.of(), config.actions(Scene.TNT_RESUMED));
	}

	@Test
	void badPartsAreSkippedWithAWarning() {
		HookConfig config = parse("""
				{"webhooks": {"ftp": {"url": "ftp://example.com"}, "bad": 3},
				 "tasks": {
				   "nope": {},
				   "tnt_stopped": {"after_ticks": 0, "actions": [
				     {"webhook": "missing"}, {"command": ""}, {"verify": "x"}, {"sing": true}, 5, {"log": 1}]}}}""");
		assertNull(config.webhooks().get("ftp").url());
		assertFalse(config.webhooks().containsKey("bad"));
		assertEquals(HookConfig.DEFAULT_TNT_STOPPED_TICKS, config.tntStoppedTicks());
		assertEquals(List.of(new Action.Log(null)), config.actions(Scene.TNT_STOPPED));
		assertEquals(9, warnings.size(), warnings.toString());
	}

	@Test
	void webhookPartsTheHttpClientRefusesAreSkippedWithAWarning() {
		HookConfig config = parse("""
				{"webhooks": {
				  "nohost": {"url": "https:/x"},
				  "headers": {"url": "https://example.com/hook", "headers": {
				    "Host": "example.com", "X-Bad": "a\\nb", "Authorization": "Bearer t"}}}}""");
		assertNull(config.webhooks().get("nohost").url());
		Webhook webhook = config.webhooks().get("headers");
		assertEquals(URI.create("https://example.com/hook"), webhook.url());
		assertEquals(Map.of("Authorization", "Bearer t"), webhook.headers());
		assertEquals(3, warnings.size(), warnings.toString());
	}
}
