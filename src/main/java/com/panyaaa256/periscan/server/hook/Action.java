package com.panyaaa256.periscan.server.hook;

import java.util.List;

/**
 * One step of a task. Messages are a key of PeriScan's language files or
 * plain text; null means the task's own message.
 */
public sealed interface Action {
	/** Writes the message to the server log and the chat of the operators online. */
	record Log(String message) implements Action {
	}

	/**
	 * Runs a command with the server's own (console) permissions; no leading '/'
	 * needed. A command that fails (or does not exist) runs on_error.
	 */
	record Command(String command) implements Action {
	}

	/** Sends the message to a webhook of the config, by name. */
	record SendWebhook(String webhook, String message) implements Action {
	}

	/** Waits the ticks before the next action, e.g. for a backup started by a command. */
	record Wait(int ticks) implements Action {
	}

	/**
	 * Verifies a Syncmatica placement with Servux and runs one of its branches
	 * when the verify is done; the actions after it wait for that.
	 *
	 * @param placement the placement's name, placeholders allowed (usually {schematic})
	 * @param then      run when the condition holds
	 * @param otherwise run when it does not ("else" in the config)
	 * @param error     run when the verify could not be done or did not see the
	 *                  whole placement (unloaded or ungenerated chunks); null
	 *                  when the config has no "error", which then runs the
	 *                  config's on_error actions instead
	 */
	record Verify(String placement, VerifyCondition when, List<Action> then, List<Action> otherwise,
			List<Action> error) implements Action {
	}
}
