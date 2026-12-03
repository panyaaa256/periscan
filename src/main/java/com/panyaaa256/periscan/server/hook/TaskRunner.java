package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.CommandCompat;
import com.panyaaa256.periscan.server.ServerConfig;
import com.panyaaa256.periscan.server.ServerLang;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the task of a scene for a profile: its actions in order, with the
 * placeholders of the scene filled in. Runs on the server thread.
 * <p>
 * A wait_ticks holds the actions after it for that many ticks.
 * <p>
 * When something goes wrong (see {@link HookConfig#onError}), the config's
 * on_error actions run with the same placeholders plus {error}; the message
 * and title become those of an error.
 */
public final class TaskRunner {
	// The message of on_error; ".title" is its title.
	private static final String ERROR_KEY = "periscan.task.error";

	/** Actions held by a wait_ticks, run at the end of the server tick they are due. */
	private record Waiting(long dueTick, Runnable then) {
	}

	// Only touched on the server thread.
	private static final List<Waiting> WAITING = new ArrayList<>();

	private final MinecraftServer server;
	private final ServerProfile profile;
	private final Scene scene;
	// The config the task started with, so a reload in the middle of a wait_ticks
	// does not mix two configs.
	private final HookConfig config;
	private final Map<String, String> vars;
	private final String sceneMessage;
	// True while running on_error: its own failures are only logged.
	private final boolean handlingError;

	private TaskRunner(MinecraftServer server, ServerProfile profile, Scene scene, HookConfig config,
			Map<String, String> sceneVars) {
		this.server = server;
		this.profile = profile;
		this.scene = scene;
		this.config = config;
		vars = new HashMap<>(sceneVars);
		vars.put("profile", profile.name());
		vars.put("schematic", profile.schematic() != null ? profile.schematic() : "");
		vars.put("dimension", profile.area().dimension());
		vars.put("scene", scene.id());
		vars.put("timestamp", Instant.now().toString());
		vars.put("title", Template.fill(ServerLang.template(scene.titleKey()), vars));
		sceneMessage = Template.fill(ServerLang.template(scene.messageKey()), vars);
		vars.put("message", sceneMessage);
		handlingError = false;
	}

	/** The runner of on_error for the failure of {@code failed}. */
	private TaskRunner(TaskRunner failed, String error) {
		server = failed.server;
		profile = failed.profile;
		scene = failed.scene;
		config = failed.config;
		vars = new HashMap<>(failed.vars);
		vars.put("error", error);
		vars.put("title", Template.fill(ServerLang.template(ERROR_KEY + ".title"), vars));
		sceneMessage = Template.fill(ServerLang.template(ERROR_KEY), vars);
		vars.put("message", sceneMessage);
		handlingError = true;
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (WAITING.isEmpty()) {
				return;
			}
			long tick = server.getTickCount();
			// Copied first: what runs may wait again, adding to WAITING.
			List<Waiting> due = WAITING.stream().filter(w -> w.dueTick() <= tick).toList();
			WAITING.removeAll(due);
			due.forEach(w -> w.then().run());
		});
		// Waiting tasks do not survive the server.
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> WAITING.clear());
	}

	/**
	 * @param sceneVars the placeholders particular to the scene, e.g. {elapsed} or {count}
	 */
	static void run(MinecraftServer server, ServerProfile profile, Scene scene, Map<String, String> sceneVars) {
		HookConfig config = ServerConfig.hooks();
		List<Action> actions = config.actions(scene);
		if (!actions.isEmpty()) {
			new TaskRunner(server, profile, scene, config, sceneVars).runFrom(actions, 0, () -> {
			});
		} else if (scene == Scene.VERIFY_ERROR) {
			// A verify that could not be done is a task gone wrong: without verify_error
			// actions of its own, on_error hears of it.
			new TaskRunner(server, profile, scene, config, sceneVars)
					.reportError("could not verify " + profile.schematic() + ": " + sceneVars.get("error"));
		}
	}

	/** Runs the actions from the index on, then {@code done}. */
	private void runFrom(List<Action> actions, int index, Runnable done) {
		for (int i = index; i < actions.size(); i++) {
			Action action = actions.get(i);
			int next = i + 1;
			if (action instanceof Action.Wait wait) {
				WAITING.add(new Waiting(server.getTickCount() + wait.ticks(), () -> {
					if (stillWatched()) {
						runFrom(actions, next, done);
					}
				}));
				return;
			}
			try {
				switch (action) {
					case Action.Log log -> log(message(log.message()));
					case Action.Command command -> runCommand(Template.fill(command.command(), vars));
					case Action.SendWebhook send -> sendWebhook(send, message(send.message()));
					case Action.Wait ignored -> throw new AssertionError();
				}
			} catch (RuntimeException e) {
				// One failing action must not stop the others, nor the server tick.
				PeriScan.LOGGER.error("PeriScan: the {} task of profile '{}' failed at {}", scene.id(), profile.name(),
						action, e);
				reportError(action + " failed: " + e);
			}
		}
		done.run();
	}

	/**
	 * Runs the command as the console, reporting a failure to on_error: a
	 * command that fails, or that is unknown or invalid and so never runs.
	 */
	private void runCommand(String command) {
		boolean[] succeeded = new boolean[1];
		CommandSourceStack source = server.createCommandSourceStack()
				// Called for every execution, e.g. once per entity of "execute as".
				.withCallback((success, result) -> succeeded[0] |= success);
		// Runs at once: tasks run at the end of the tick, outside other commands.
		server.getCommands().performPrefixedCommand(source, command);
		if (!succeeded[0]) {
			reportError("the command failed: /" + command);
		}
	}

	/**
	 * Whether the task's profile is still watched, as the watch checks before it
	 * starts a task; checked when a wait_ticks resumes the task, ticks
	 * later. When it is not, the rest of the task is dropped.
	 */
	private boolean stillWatched() {
		ServerProfile current = ServerProfileStore.get(profile.name());
		if (ServerConfig.hooks().enabled() && current != null && current.watch()) {
			return true;
		}
		PeriScan.LOGGER.info("PeriScan: dropped the rest of the {} task of profile '{}': it is no longer watched",
				scene.id(), profile.name());
		return false;
	}

	/** The action's message (a language key or plain text), or the scene's own. */
	private String message(String message) {
		if (message == null) {
			return sceneMessage;
		}
		return Template.fill(ServerLang.has(message) ? ServerLang.template(message) : message, vars);
	}

	private void log(String text) {
		PeriScan.LOGGER.info("PeriScan: {}", text);
		Component chat = Component.literal("PeriScan: " + text);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			// Those who may run /periserver: the ones who set the watching up.
			if (CommandCompat.hasLevel(player, ServerConfig.profiles().manageLevel())) {
				player.sendSystemMessage(chat);
			}
		}
	}

	private void sendWebhook(Action.SendWebhook send, String message) {
		Webhook webhook = config.webhooks().get(send.webhook());
		if (webhook == null || webhook.url() == null) {
			PeriScan.LOGGER.warn("PeriScan: the webhook '{}' has no URL in the server config; not sent", send.webhook());
			return;
		}
		Map<String, String> withMessage = new HashMap<>(vars);
		withMessage.put("message", message);
		WebhookSender.send(webhook, withMessage, error -> server.execute(() -> reportError(error)));
	}

	/** Runs on_error for the failure; failures of on_error itself are only logged. */
	private void reportError(String error) {
		if (handlingError || config.onError().isEmpty()) {
			return;
		}
		new TaskRunner(this, error).runFrom(config.onError(), 0, () -> {
		});
	}
}
