package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The watching part of the server config: whether watching is on, the
 * webhooks, the tasks of each scene and when to verify, shared by every
 * watched profile.
 * <p>
 * Parsing is lenient: a part that cannot be understood is skipped with a
 * warning, and the rest of the config still applies. Keys the config does not
 * know are reported too, so a misspelt one does not go unnoticed.
 *
 * @param tntStoppedTicks how long without TNT counts as stopped (after_ticks of tnt_stopped)
 * @param onError         run when a task goes wrong: a verify_error without actions
 *                        of its own, a webhook not delivered, a command that fails
 *                        or an action that throws. Its own failures are only logged.
 */
public record HookConfig(boolean enabled, Map<String, Webhook> webhooks, Map<Scene, List<Action>> tasks,
		int tntStoppedTicks, ObsidianClusters.Settings obsidian, VerifySettings verify,
		List<Action> onError) {
	/** 30 seconds at 20 ticks a second: long enough to also cover the eater's return trip. */
	public static final int DEFAULT_TNT_STOPPED_TICKS = 600;
	// The longest time setting: a day of game ticks.
	private static final int MAX_TICKS = 24 * 60 * 60 * 20;

	/** The config of a server without a config file: watching on, no tasks. */
	public static final HookConfig DEFAULT = new HookConfig(true, Map.of(), Map.of(),
			DEFAULT_TNT_STOPPED_TICKS, ObsidianClusters.Settings.DEFAULT, VerifySettings.NONE, List.of());

	private static final Set<String> ROOT_KEYS = Set.of("enabled", "webhooks", "tasks", "verify", "on_error", "permissions", "profiles");
	private static final Set<String> WEBHOOK_KEYS = Set.of("url", "headers", "body");
	private static final Set<String> VERIFY_KEYS = Set.of("on", "max", "load_chunks", "generate_chunks");
	private static final Set<String> TASK_KEYS = Set.of("actions");
	private static final Set<String> TNT_STOPPED_KEYS = Set.of("actions", "after_ticks");
	private static final Set<String> OBSIDIAN_KEYS =
			Set.of("actions", "merge_distance", "settle_ticks", "max_wait_ticks", "remember_ticks");
	private static final List<String> ACTION_TYPES = List.of("log", "command", "webhook", "wait_ticks");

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
		warnUnknownKeys(root, ROOT_KEYS, null, warn);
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
					warn.accept("unknown task \"" + entry.getKey() + "\"; known tasks are " + Scene.ids());
					continue;
				}
				if (!entry.getValue().isJsonObject()) {
					warn.accept(where + " is not an object; skipped");
					continue;
				}
				JsonObject task = entry.getValue().getAsJsonObject();
				warnUnknownKeys(task, switch (scene) {
					case TNT_STOPPED -> TNT_STOPPED_KEYS;
					case OBSIDIAN_APPEARED -> OBSIDIAN_KEYS;
					default -> TASK_KEYS;
				}, where, warn);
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
				parseVerify(root.get("verify"), warn), parseActions(root.get("on_error"), "on_error", webhooks, warn));
	}

	private static VerifySettings parseVerify(JsonElement element, Consumer<String> warn) {
		if (element == null) {
			return VerifySettings.NONE;
		}
		if (!element.isJsonObject()) {
			warn.accept("\"verify\" is not an object; nothing is verified");
			return VerifySettings.NONE;
		}
		JsonObject verify = element.getAsJsonObject();
		warnUnknownKeys(verify, VERIFY_KEYS, "verify", warn);

		Set<Scene> on = EnumSet.noneOf(Scene.class);
		JsonElement onElement = verify.get("on");
		if (onElement == null || !onElement.isJsonArray()) {
			warn.accept("verify.on must be a list of scenes, like [\"tnt_stopped\"]; nothing is verified");
		} else {
			for (JsonElement item : onElement.getAsJsonArray()) {
				Scene scene = isString(item) ? Scene.byId(item.getAsString()) : null;
				if (scene == null || !scene.startsVerify()) {
					warn.accept("verify.on: " + item + " is not a scene that can start a verify (tnt_stopped, "
							+ "tnt_resumed, obsidian_appeared); skipped");
				} else {
					on.add(scene);
				}
			}
		}

		Map<String, Integer> max = VerifySettings.EXACT;
		JsonElement maxElement = verify.get("max");
		if (maxElement != null && !maxElement.isJsonObject()) {
			warn.accept("verify.max is not an object like {\"extra\": 0}; the world must match exactly");
		} else if (maxElement != null) {
			Map<String, Integer> limits = new LinkedHashMap<>();
			for (Map.Entry<String, JsonElement> limit : maxElement.getAsJsonObject().entrySet()) {
				String at = "verify.max." + limit.getKey();
				if (!VerifySettings.COUNTS.contains(limit.getKey())) {
					warn.accept(at + " is not a count; the counts are " + String.join(", ", VerifySettings.COUNTS)
							+ "; skipped");
					continue;
				}
				JsonElement value = limit.getValue();
				if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
					double number = value.getAsDouble();
					if (number == Math.floor(number) && number >= 0 && number <= Integer.MAX_VALUE) {
						limits.put(limit.getKey(), (int) number);
						continue;
					}
				}
				warn.accept(at + " must be a whole number, 0 or more; skipped");
			}
			max = Map.copyOf(limits);
		}
		Boolean loadChunks = optionalBool(verify, "load_chunks", warn);
		Boolean generateChunks = optionalBool(verify, "generate_chunks", warn);
		if (Boolean.TRUE.equals(generateChunks) && Boolean.FALSE.equals(loadChunks)) {
			// A chunk is generated by loading it, so generating needs loading.
			warn.accept("verify.generate_chunks needs verify.load_chunks; load_chunks is turned on");
			loadChunks = true;
		}
		return new VerifySettings(Set.copyOf(on), max, loadChunks, generateChunks);
	}

	/** verify.key as true or false, or null when it is left out (or not a boolean, with a warning). */
	private static Boolean optionalBool(JsonObject verify, String key, Consumer<String> warn) {
		JsonElement element = verify.get(key);
		if (element == null) {
			return null;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
			return element.getAsBoolean();
		}
		warn.accept("verify." + key + " is not true or false; Servux's own setting is used");
		return null;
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
			warnUnknownKeys(webhook, WEBHOOK_KEYS, where, warn);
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

	/**
	 * Reads an action: exactly one of log, command, webhook or wait_ticks, and a
	 * message for log and webhook.
	 */
	private static Action parseAction(JsonObject action, String at, Map<String, Webhook> webhooks,
			Consumer<String> warn) {
		List<String> types = ACTION_TYPES.stream().filter(action::has).toList();
		if (types.size() != 1) {
			warn.accept(at + (types.isEmpty() ? " is none of " : " is more than one of ") + String.join(", ", ACTION_TYPES)
					+ "; skipped");
			return null;
		}
		String type = types.getFirst();
		warnUnknownKeys(action, type.equals("log") || type.equals("webhook") ? Set.of(type, "message") : Set.of(type), at, warn);

		JsonElement messageElement = action.get("message");
		String message = null;
		if (messageElement != null && isString(messageElement)) {
			message = messageElement.getAsString();
		} else if (messageElement != null && (type.equals("log") || type.equals("webhook"))) {
			warn.accept(at + ".message is not a string; using the task's own message");
		}

		switch (type) {
			case "log" -> {
				return new Action.Log(message);
			}
			case "command" -> {
				JsonElement command = action.get("command");
				if (!isString(command) || command.getAsString().isBlank()) {
					warn.accept(at + ".command is not a command; skipped");
					return null;
				}
				String text = command.getAsString().strip();
				return new Action.Command(text.startsWith("/") ? text.substring(1) : text);
			}
			case "wait_ticks" -> {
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
			default -> {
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
		}
	}

	/**
	 * Reports the keys of the object that are not among the known ones.
	 *
	 * @param where the object's path in the config, or null for the root
	 */
	private static void warnUnknownKeys(JsonObject object, Set<String> known, String where, Consumer<String> warn) {
		for (String key : object.keySet()) {
			if (!known.contains(key)) {
				warn.accept((where == null ? "" : where + ": ") + "unknown key \"" + key + "\"; ignored");
			}
		}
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
