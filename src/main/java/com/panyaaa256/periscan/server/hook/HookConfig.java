package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The watching part of the server config: whether watching is on, the
 * webhooks and the tasks of each scene, shared by every watched profile.
 * <p>
 * Parsing is lenient: a part that cannot be understood is skipped with a
 * warning, and the rest of the config still applies.
 *
 * @param tntStoppedTicks how long without TNT counts as stopped (after_ticks of tnt_stopped)
 * @param onError         run when a task goes wrong: a verify without its own
 *                        "error" actions fails, a webhook is not delivered or
 *                        an action throws. Never verifies, and its own failures
 *                        are only logged.
 */
public record HookConfig(boolean enabled, Map<String, Webhook> webhooks, Map<Scene, List<Action>> tasks,
		int tntStoppedTicks, ObsidianClusters.Settings obsidian, List<Action> onError) {
	/** 30 seconds at 20 ticks a second: long enough to also cover the eater's return trip. */
	public static final int DEFAULT_TNT_STOPPED_TICKS = 600;
	// The longest time setting: a day of game ticks.
	private static final int MAX_TICKS = 24 * 60 * 60 * 20;

	/** The config of a server without a config file: watching on, no tasks. */
	public static final HookConfig DEFAULT = new HookConfig(true, Map.of(), Map.of(),
			DEFAULT_TNT_STOPPED_TICKS, ObsidianClusters.Settings.DEFAULT, List.of());

	/** The actions of the scene, empty when it has no task. */
	public List<Action> actions(Scene scene) {
		return tasks.getOrDefault(scene, List.of());
	}

	/**
	 * Reads the watching part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	public static HookConfig parse(JsonObject root, Consumer<String> warn) {
		boolean enabled = !root.has("enabled") || bool(root.get("enabled"), true, "enabled", warn);
		Map<String, Webhook> webhooks = parseWebhooks(root.get("webhooks"), warn);

		Map<Scene, List<Action>> tasks = new EnumMap<>(Scene.class);
		int tntStoppedTicks = DEFAULT.tntStoppedTicks();
		ObsidianClusters.Settings obsidian = ObsidianClusters.Settings.DEFAULT;
		JsonElement tasksElement = root.get("tasks");
		if (tasksElement != null && !tasksElement.isJsonObject()) {
			warn.accept("\"tasks\" is not an object; there are no tasks");
		} else if (tasksElement != null) {
			for (Map.Entry<String, JsonElement> entry : tasksElement.getAsJsonObject().entrySet()) {
				String where = "tasks." + entry.getKey();
				Scene scene = Scene.byId(entry.getKey());
				if (scene == null) {
					warn.accept("unknown task \"" + entry.getKey() + "\"; known tasks are tnt_stopped, tnt_resumed, obsidian_appeared");
					continue;
				}
				if (!entry.getValue().isJsonObject()) {
					warn.accept(where + " is not an object; skipped");
					continue;
				}
				JsonObject task = entry.getValue().getAsJsonObject();
				tasks.put(scene, parseActions(task.get("actions"), where + ".actions", webhooks, warn));
				switch (scene) {
					case TNT_STOPPED -> tntStoppedTicks =
							ticks(task, "after_ticks", DEFAULT_TNT_STOPPED_TICKS, 1, where, warn);
					case OBSIDIAN_APPEARED -> {
						ObsidianClusters.Settings d = ObsidianClusters.Settings.DEFAULT;
						obsidian = new ObsidianClusters.Settings(
								integer(task, "merge_distance", d.mergeDistance(), 0, 16, where, warn),
								ticks(task, "settle_ticks", d.settleTicks(), 1, where, warn),
								ticks(task, "max_wait_ticks", d.maxWaitTicks(), 1, where, warn),
								ticks(task, "remember_ticks", d.rememberTicks(), 0, where, warn));
					}
					default -> {
					}
				}
			}
		}
		return new HookConfig(enabled, Map.copyOf(webhooks), Map.copyOf(tasks), tntStoppedTicks, obsidian,
				parseOnError(root.get("on_error"), webhooks, warn));
	}

	/** The on_error actions; a verify there could fail again, so it is skipped. */
	private static List<Action> parseOnError(JsonElement element, Map<String, Webhook> webhooks, Consumer<String> warn) {
		List<Action> actions = new ArrayList<>();
		List<Action> parsed = parseActions(element, "on_error", webhooks, warn);
		for (int i = 0; i < parsed.size(); i++) {
			if (parsed.get(i) instanceof Action.Verify) {
				warn.accept("on_error cannot verify; its verify action was skipped");
			} else {
				actions.add(parsed.get(i));
			}
		}
		return List.copyOf(actions);
	}

	private static Map<String, Webhook> parseWebhooks(JsonElement element, Consumer<String> warn) {
		Map<String, Webhook> webhooks = new LinkedHashMap<>();
		if (element == null) {
			return webhooks;
		}
		if (!element.isJsonObject()) {
			warn.accept("\"webhooks\" is not an object; there are no webhooks");
			return webhooks;
		}
		for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
			String name = entry.getKey();
			String where = "webhooks." + name;
			if (!entry.getValue().isJsonObject()) {
				warn.accept(where + " is not an object; skipped");
				continue;
			}
			JsonObject webhook = entry.getValue().getAsJsonObject();
			URI url = parseUrl(webhook.get("url"), where, warn);

			Map<String, String> headers = new LinkedHashMap<>();
			JsonElement headersElement = webhook.get("headers");
			if (headersElement != null && headersElement.isJsonObject()) {
				for (Map.Entry<String, JsonElement> header : headersElement.getAsJsonObject().entrySet()) {
					if (!isString(header.getValue())) {
						warn.accept(where + ".headers." + header.getKey() + " is not a string; skipped");
						continue;
					}
					try {
						// The HTTP client refuses some headers (Host, Content-Length, ...) and
						// values with line breaks; find out now rather than on every send.
						HttpRequest.newBuilder().setHeader(header.getKey(), header.getValue().getAsString());
						headers.put(header.getKey(), header.getValue().getAsString());
					} catch (IllegalArgumentException e) {
						warn.accept(where + ".headers." + header.getKey() + " cannot be sent (" + e.getMessage()
								+ "); skipped");
					}
				}
			} else if (headersElement != null) {
				warn.accept(where + ".headers is not an object; skipped");
			}

			JsonElement body = webhook.get("body");
			if (body != null && body.isJsonNull()) {
				body = null;
			} else if (body != null && !body.isJsonObject() && !body.isJsonArray() && !isString(body)) {
				warn.accept(where + ".body must be a JSON object, an array or a string; using the Discord body");
				body = null;
			}
			webhooks.put(name, new Webhook(name, url, Map.copyOf(headers), body));
		}
		return webhooks;
	}

	/** The webhook's URL; null (the webhook is skipped) when empty or not http(s). */
	private static URI parseUrl(JsonElement element, String where, Consumer<String> warn) {
		if (element == null || (isString(element) && element.getAsString().isBlank())) {
			// An empty URL is how the template leaves a webhook unset: no warning.
			return null;
		}
		if (!isString(element)) {
			warn.accept(where + ".url is not a string; the webhook is skipped");
			return null;
		}
		try {
			URI url = URI.create(element.getAsString().strip());
			if ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme())) {
				// Also refuses what the HTTP client cannot send to, such as a URL without a host.
				HttpRequest.newBuilder(url);
				return url;
			}
		} catch (IllegalArgumentException ignored) {
			// Reported below.
		}
		warn.accept(where + ".url is not an http(s) URL; the webhook is skipped");
		return null;
	}

	/**
	 * @param where the path of the list in the config, e.g. tasks.tnt_stopped.actions
	 */
	private static List<Action> parseActions(JsonElement element, String where, Map<String, Webhook> webhooks,
			Consumer<String> warn) {
		List<Action> actions = new ArrayList<>();
		if (element == null) {
			return List.of();
		}
		if (!element.isJsonArray()) {
			warn.accept(where + " is not a list; it has no actions");
			return List.of();
		}
		int index = 0;
		for (JsonElement item : element.getAsJsonArray()) {
			String at = where + "[" + index++ + "]";
			if (!item.isJsonObject()) {
				warn.accept(at + " is not an object; skipped");
				continue;
			}
			Action action = parseAction(item.getAsJsonObject(), at, webhooks, warn);
			if (action != null) {
				actions.add(action);
			}
		}
		return List.copyOf(actions);
	}

	private static Action parseAction(JsonObject action, String at, Map<String, Webhook> webhooks,
			Consumer<String> warn) {
		JsonElement messageElement = action.get("message");
		String message = null;
		if (messageElement != null && isString(messageElement)) {
			message = messageElement.getAsString();
		} else if (messageElement != null) {
			warn.accept(at + ".message is not a string; using the task's own message");
		}

		if (action.has("log")) {
			return new Action.Log(message);
		}
		if (action.has("command")) {
			JsonElement command = action.get("command");
			if (!isString(command) || command.getAsString().isBlank()) {
				warn.accept(at + ".command is not a command; skipped");
				return null;
			}
			String text = command.getAsString().strip();
			return new Action.Command(text.startsWith("/") ? text.substring(1) : text);
		}
		if (action.has("wait_ticks")) {
			JsonElement ticks = action.get("wait_ticks");
			if (ticks.isJsonPrimitive() && ticks.getAsJsonPrimitive().isNumber()) {
				double value = ticks.getAsDouble();
				if (value == Math.floor(value) && value >= 1 && value <= MAX_TICKS) {
					return new Action.Wait((int) value);
				}
			}
			warn.accept(at + ".wait_ticks must be a whole number from 1 to " + MAX_TICKS + "; skipped");
			return null;
		}
		if (action.has("webhook")) {
			JsonElement name = action.get("webhook");
			if (!isString(name)) {
				warn.accept(at + ".webhook is not the name of a webhook; skipped");
				return null;
			}
			if (!webhooks.containsKey(name.getAsString())) {
				warn.accept(at + " names the webhook \"" + name.getAsString() + "\", which is not in \"webhooks\"; skipped");
				return null;
			}
			return new Action.SendWebhook(name.getAsString(), message);
		}
		if (action.has("verify")) {
			return parseVerify(action, at, webhooks, warn);
		}
		warn.accept(at + " is none of log, command, webhook, wait_ticks or verify; skipped");
		return null;
	}

	private static Action parseVerify(JsonObject action, String at, Map<String, Webhook> webhooks,
			Consumer<String> warn) {
		JsonElement placement = action.get("verify");
		if (!isString(placement) || placement.getAsString().isBlank()) {
			warn.accept(at + ".verify is not the name of a placement (usually \"{schematic}\"); skipped");
			return null;
		}
		VerifyCondition when = VerifyCondition.PERFECT;
		JsonElement whenElement = action.get("when");
		if (whenElement != null) {
			if (!isString(whenElement)) {
				warn.accept(at + ".when is not a condition like \"extra == 0\"; skipped");
				return null;
			}
			try {
				when = VerifyCondition.parse(whenElement.getAsString());
			} catch (IllegalArgumentException e) {
				warn.accept(at + ".when: " + e.getMessage() + "; skipped");
				return null;
			}
		}
		return new Action.Verify(placement.getAsString().strip(), when,
				parseActions(action.get("then"), at + ".then", webhooks, warn),
				parseActions(action.get("else"), at + ".else", webhooks, warn),
				// Without "error", a failure runs on_error; an empty list runs nothing.
				action.has("error") ? parseActions(action.get("error"), at + ".error", webhooks, warn) : null);
	}

	private static int ticks(JsonObject task, String key, int fallback, int min, String where, Consumer<String> warn) {
		return integer(task, key, fallback, min, MAX_TICKS, where, warn);
	}

	private static int integer(JsonObject task, String key, int fallback, int min, int max, String where,
			Consumer<String> warn) {
		JsonElement element = task.get(key);
		if (element == null) {
			return fallback;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
			double value = element.getAsDouble();
			if (value == Math.floor(value) && value >= min && value <= max) {
				return (int) value;
			}
		}
		warn.accept(where + "." + key + " must be a whole number from " + min + " to " + max + "; using " + fallback);
		return fallback;
	}

	private static boolean bool(JsonElement element, boolean fallback, String where, Consumer<String> warn) {
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
			return element.getAsBoolean();
		}
		warn.accept(where + " must be true or false; using " + fallback);
		return fallback;
	}

	private static boolean isString(JsonElement element) {
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
	}
}
