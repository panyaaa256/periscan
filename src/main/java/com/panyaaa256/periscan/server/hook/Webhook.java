package com.panyaaa256.periscan.server.hook;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.net.URI;
import java.util.Map;

/**
 * A webhook of the server config. What is sent depends on its body:
 * <ul>
 *   <li>none: the built-in Discord template, the message in an embed;</li>
 *   <li>a JSON object or array: that JSON, its strings' placeholders filled;</li>
 *   <li>a string: that text, its placeholders filled, as text/plain.</li>
 * </ul>
 *
 * @param url     where to POST, or null when the config leaves it empty (the
 *                webhook is then skipped)
 * @param headers extra request headers; they can replace the Content-Type
 * @param body    the body template, or null for the Discord one
 */
public record Webhook(String name, URI url, Map<String, String> headers, JsonElement body) {
	/** The Discord body: the message as the description of an embed titled after the task. */
	static final JsonElement DISCORD_BODY = JsonParser.parseString("""
			{
			  "username": "PeriScan",
			  "allowed_mentions": {"parse": []},
			  "embeds": [{
			    "title": "{title}",
			    "description": "{message}",
			    "color": 16747520,
			    "footer": {"text": "{profile}"},
			    "timestamp": "{timestamp}"
			  }]
			}""");

	/** A request body and its content type. */
	public record Request(String contentType, String body) {
	}

	/** The body to send, with the placeholders filled. */
	public Request request(Map<String, String> vars) {
		JsonElement template = body != null ? body : DISCORD_BODY;
		if (template.isJsonPrimitive() && template.getAsJsonPrimitive().isString()) {
			return new Request("text/plain; charset=utf-8", Template.fill(template.getAsString(), vars));
		}
		return new Request("application/json", Template.fill(template, vars).toString());
	}
}
