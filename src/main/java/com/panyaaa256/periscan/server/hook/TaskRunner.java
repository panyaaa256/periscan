package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.CommandCompat;
import com.panyaaa256.periscan.server.ServerConfig;
import com.panyaaa256.periscan.server.ServerLang;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the task of a scene for a profile: its actions in order, with the
 * placeholders of the scene filled in. Runs on the server thread, at the end
 * of a tick.
 */
public final class TaskRunner {
	private TaskRunner() {
	}

	/**
	 * @param sceneVars the placeholders particular to the scene, e.g. {elapsed} or {count}
	 */
	static void run(MinecraftServer server, ServerProfile profile, Scene scene, Map<String, String> sceneVars) {
		HookConfig config = ServerConfig.hooks();
		List<Action> actions = config.actions(scene);
		if (actions.isEmpty()) {
			return;
		}
		Map<String, String> vars = new HashMap<>(sceneVars);
		vars.put("profile", profile.name());
		vars.put("schematic", profile.schematic() != null ? profile.schematic() : "");
		vars.put("dimension", profile.area().dimension());
		vars.put("scene", scene.id());
		vars.put("timestamp", Instant.now().toString());
		vars.put("title", Template.fill(ServerLang.template(scene.titleKey()), vars));
		String sceneMessage = Template.fill(ServerLang.template(scene.messageKey()), vars);
		vars.put("message", sceneMessage);

		for (Action action : actions) {
			try {
				switch (action) {
					case Action.Log log -> log(server, message(log.message(), sceneMessage, vars));
					case Action.Command command -> server.getCommands().performPrefixedCommand(
							server.createCommandSourceStack(), Template.fill(command.command(), vars));
					case Action.SendWebhook send -> sendWebhook(config, send, message(send.message(), sceneMessage, vars), vars);
				}
			} catch (RuntimeException e) {
				// One failing action must not stop the others, nor the server tick.
				PeriScan.LOGGER.error("PeriScan: the {} task of profile '{}' failed at {}", scene.id(), profile.name(),
						action, e);
			}
		}
	}

	/** The action's message (a language key or plain text), or the scene's own. */
	private static String message(String message, String sceneMessage, Map<String, String> vars) {
		if (message == null) {
			return sceneMessage;
		}
		return Template.fill(ServerLang.has(message) ? ServerLang.template(message) : message, vars);
	}

	private static void log(MinecraftServer server, String text) {
		PeriScan.LOGGER.info("PeriScan: {}", text);
		Component chat = Component.literal("PeriScan: " + text);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			// Those who may run /periserver: the ones who set the watching up.
			if (CommandCompat.hasLevel(player, ServerConfig.profiles().manageLevel())) {
				player.sendSystemMessage(chat);
			}
		}
	}

	private static void sendWebhook(HookConfig config, Action.SendWebhook send, String message,
			Map<String, String> vars) {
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
