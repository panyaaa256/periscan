package com.panyaaa256.periscan.server.hook;

/**
 * One step of a task. Messages are a key of PeriScan's language files or
 * plain text; null means the task's own message.
 */
public sealed interface Action {
	/** Writes the message to the server log and the chat of the operators online. */
	record Log(String message) implements Action {
	}

	/** Runs a command with the server's own (console) permissions; no leading '/' needed. */
	record Command(String command) implements Action {
	}

	/** Sends the message to a webhook of the config, by name. */
	record SendWebhook(String webhook, String message) implements Action {
	}
}
