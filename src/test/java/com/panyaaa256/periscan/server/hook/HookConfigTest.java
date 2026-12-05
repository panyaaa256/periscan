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
import java.util.Set;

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

	@Test
	void readsVerify() {
		HookConfig config = parse("""
				{"verify": {"on": ["tnt_stopped", "obsidian_appeared"], "max": {"extra": 0, "missing": 4}},
				 "tasks": {"verify_passed": {"actions": [{"command": "player bot use once"}]},
				           "verify_failed": {"actions": [{"log": {}}]},
				           "verify_error": {"actions": [{"log": {}}]}}}""");
		assertEquals(List.of(), warnings);
		assertEquals(new VerifySettings(Set.of(Scene.TNT_STOPPED, Scene.OBSIDIAN_APPEARED),
				Map.of("extra", 0, "missing", 4), null, null), config.verify());
		assertEquals(List.of(new Action.Command("player bot use once")), config.actions(Scene.VERIFY_PASSED));
	}

	@Test
	void readsWaitTicks() {
		HookConfig config = parse("""
				{"tasks": {"tnt_stopped": {"actions": [{"wait_ticks": 200}, {"wait_ticks": 0}, {"wait_ticks": 1.5}]}}}""");
		assertEquals(List.of(new Action.Wait(200)), config.actions(Scene.TNT_STOPPED));
		assertEquals(2, warnings.size(), warnings.toString());
	}

	@Test
	void readsOnError() {
		HookConfig config = parse("""
				{"on_error": [{"log": {}}, {"wait_ticks": 20}, {"command": "say {error}"}]}""");
		assertEquals(List.of(), warnings);
		assertEquals(List.of(new Action.Log(null), new Action.Wait(20), new Action.Command("say {error}")),
				config.onError());
		assertEquals(List.of(), HookConfig.DEFAULT.onError());
	}

	@Test
	void theOldVerifyActionIsNotAnAction() {
		HookConfig config = parse("""
				{"tasks": {"tnt_stopped": {"actions": [{"verify": "{schematic}", "then": []}]}}}""");
		assertEquals(List.of(), config.actions(Scene.TNT_STOPPED));
		assertEquals(List.of("tasks.tnt_stopped.actions[0] is none of log, command, webhook, wait_ticks; skipped"),
				warnings);
	}

	@Test
	void withoutMaxTheWorldMustMatchExactly() {
		HookConfig config = parse("""
				{"verify": {"on": ["tnt_stopped"]}}""");
		assertEquals(List.of(), warnings);
		assertEquals(VerifySettings.EXACT, config.verify().max());
	}

	@Test
	void badVerifyPartsAreSkippedWithAWarning() {
		HookConfig config = parse("""
				{"verify": {"on": ["verify_failed", "nope", 3, "tnt_resumed"],
				            "max": {"extra": -1, "tnt": 0, "wrong": 1.5, "missing": 2},
				            "when": "extra == 0"}}""");
		assertEquals(new VerifySettings(Set.of(Scene.TNT_RESUMED), Map.of("missing", 2), null, null), config.verify());
		// when, verify_failed, nope, 3, extra, tnt, wrong
		assertEquals(7, warnings.size(), warnings.toString());
	}

	@Test
	void readsWhetherToLoadAndGenerateChunks() {
		HookConfig config = parse("""
				{"verify": {"on": ["tnt_stopped"], "load_chunks": true, "generate_chunks": true}}""");
		assertEquals(List.of(), warnings);
		assertEquals(true, config.verify().loadChunks());
		assertEquals(true, config.verify().generateChunks());
	}

	@Test
	void chunkSettingsLeftOutAreLeftToServux() {
		HookConfig config = parse("""
				{"verify": {"on": ["tnt_stopped"], "load_chunks": "yes"}}""");
		assertEquals(null, config.verify().loadChunks());
		assertEquals(null, config.verify().generateChunks());
		assertEquals(1, warnings.size(), warnings.toString());
	}

	@Test
	void generatingChunksLoadsThem() {
		HookConfig config = parse("""
				{"verify": {"on": ["tnt_stopped"], "load_chunks": false, "generate_chunks": true}}""");
		assertEquals(true, config.verify().loadChunks());
		assertEquals(1, warnings.size(), warnings.toString());
	}

	@Test
	void verifyWithoutOnVerifiesNothing() {
		HookConfig config = parse("""
				{"verify": {"max": {"extra": 0}}}""");
		assertEquals(Set.of(), config.verify().on());
		assertEquals(1, warnings.size(), warnings.toString());
	}

	@Test
	void theProfileSettingsAreNotUnknownKeys() {
		parse("""
				{"permissions": {"sync": 0, "manage": 2}, "profiles": {"max_count": 100}}""");
		assertEquals(List.of(), warnings);
	}

	@Test
	void unknownKeysAreReported() {
		HookConfig config = parse("""
				{"enabeld": false,
				 "webhooks": {"d": {"url": "https://example.com/x", "headrs": {}}},
				 "tasks": {"tnt_stopped": {"after_tick": 900, "actions": [
				   {"log": {}, "mesage": "hi"},
				   {"command": "say hi", "message": "hi"},
				   {"log": {}, "webhook": "d"}]},
				   "tnt_resumed": {"after_ticks": 10}}}""");
		assertTrue(config.enabled());
		assertEquals(List.of(new Action.Log(null), new Action.Command("say hi")), config.actions(Scene.TNT_STOPPED));
		assertEquals(List.of(
				"unknown key \"enabeld\"; ignored",
				"webhooks.d: unknown key \"headrs\"; ignored",
				"tasks.tnt_stopped: unknown key \"after_tick\"; ignored",
				"tasks.tnt_stopped.actions[0]: unknown key \"mesage\"; ignored",
				"tasks.tnt_stopped.actions[1]: unknown key \"message\"; ignored",
				"tasks.tnt_stopped.actions[2] is more than one of log, command, webhook, wait_ticks; skipped",
				"tasks.tnt_resumed: unknown key \"after_ticks\"; ignored"), warnings);
	}

	@Test
	void passesWhenEveryCountIsWithinItsMax() {
		VerifySettings settings = new VerifySettings(Set.of(), Map.of("extra", 0, "missing", 4), null, null);
		assertTrue(settings.passes(Map.of("extra", 0, "missing", 4, "wrong", 9)));
		assertFalse(settings.passes(Map.of("extra", 1, "missing", 0)));
		assertFalse(settings.passes(Map.of("extra", 0, "missing", 5)));
		assertTrue(VerifySettings.NONE.passes(Map.of("mismatches", 0)));
		assertFalse(VerifySettings.NONE.passes(Map.of("mismatches", 1)));
	}
}
