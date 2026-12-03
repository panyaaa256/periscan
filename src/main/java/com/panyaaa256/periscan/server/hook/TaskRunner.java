package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.CommandCompat;
import com.panyaaa256.periscan.server.ServerConfig;
import com.panyaaa256.periscan.server.ServerLang;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the task of a scene for a profile: its actions in order, with the
 * placeholders of the scene filled in. Runs on the server thread.
 * <p>
 * A verify takes a while: the actions after it, and the branch it picks, run
 * when Servux has finished, ticks later. The verify counts are then
 * placeholders too.
 */
public final class TaskRunner {
	private final MinecraftServer server;
	private final ServerProfile profile;
	private final Scene scene;
	// The config the task started with, so a reload in the middle of a verify
	// does not mix two configs.
	private final HookConfig config;
	private final Map<String, String> vars;
	private final String sceneMessage;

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
		}
	}

	/** Runs the actions from the index on, then {@code done}. */
	private void runFrom(List<Action> actions, int index, Runnable done) {
		for (int i = index; i < actions.size(); i++) {
			Action action = actions.get(i);
			if (action instanceof Action.Verify verify) {
				int next = i + 1;
				verify(verify, () -> runFrom(actions, next, done));
				return;
			}
			try {
				switch (action) {
					case Action.Log log -> log(message(log.message()));
					case Action.Command command -> server.getCommands().performPrefixedCommand(
							server.createCommandSourceStack(), Template.fill(command.command(), vars));
					case Action.SendWebhook send -> sendWebhook(send, message(send.message()));
					case Action.Verify ignored -> throw new AssertionError();
				}
			} catch (RuntimeException e) {
				// One failing action must not stop the others, nor the server tick.
				PeriScan.LOGGER.error("PeriScan: the {} task of profile '{}' failed at {}", scene.id(), profile.name(),
						action, e);
			}
		}
		done.run();
	}

	private void verify(Action.Verify verify, Runnable then) {
		String placement = Template.fill(verify.placement(), vars);
		vars.put("error", "");
		// An earlier verify of this task left its counts; a failed verify has none to replace them.
		VerifyCondition.COUNTS.forEach(vars::remove);
		vars.remove("unloaded");
		vars.remove("ungenerated");
		if (placement.isBlank()) {
			verified(verify, ServuxVerify.Outcome.failed("the profile has no schematic; set one with /periserver schematic"), then);
			return;
		}
		ServuxVerify.start(server, placement, outcome -> verified(verify, outcome, then));
	}

	private void verified(Action.Verify verify, ServuxVerify.Outcome outcome, Runnable then) {
		if (!stillWatched()) {
			// The profile stopped being watched, or the hooks were turned off, while Servux was verifying.
			PeriScan.LOGGER.info("PeriScan: dropped the rest of the {} task of profile '{}': it is no longer watched",
					scene.id(), profile.name());
			return;
		}
		outcome.counts().forEach((name, count) -> vars.put(name, Integer.toString(count)));
		List<Action> branch;
		if (outcome.error() != null) {
			vars.put("error", outcome.error());
			PeriScan.LOGGER.warn("PeriScan: could not verify the schematic of profile '{}': {}", profile.name(),
					outcome.error());
			branch = verify.error();
		} else {
			branch = verify.when().test(outcome.counts()) ? verify.then() : verify.otherwise();
		}
		runFrom(branch, 0, then);
	}

	/** Whether the task's profile is still watched, as the watch checks before it starts a task. */
	private boolean stillWatched() {
		ServerProfile current = ServerProfileStore.get(profile.name());
		return ServerConfig.hooks().enabled() && current != null && current.watch();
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
		WebhookSender.send(webhook, withMessage);
	}
}
