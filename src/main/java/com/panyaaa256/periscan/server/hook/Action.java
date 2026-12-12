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

}
