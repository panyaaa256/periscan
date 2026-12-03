package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;

import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * Sends webhooks in the background, so a slow or unreachable endpoint never
 * holds up the server thread. Failures are logged and not retried.
 */
final class WebhookSender {
	private static final Duration TIMEOUT = Duration.ofSeconds(15);
	private static HttpClient client;

	private WebhookSender() {
	}

	private static synchronized HttpClient client() {
		if (client == null) {
			client = HttpClient.newBuilder()
					.connectTimeout(TIMEOUT)
					// Follow the JVM's proxy settings, as the rest of the server does.
					.proxy(ProxySelector.getDefault())
					.followRedirects(HttpClient.Redirect.NORMAL)
					.build();
		}
		return client;
	}

	static void send(Webhook webhook, Map<String, String> vars) {
		Webhook.Request request = webhook.request(vars);
		HttpRequest.Builder builder = HttpRequest.newBuilder(webhook.url())
				.timeout(TIMEOUT)
				.header("Content-Type", request.contentType())
				.header("User-Agent", "PeriScan");
		webhook.headers().forEach(builder::setHeader);
		HttpRequest httpRequest = builder.POST(HttpRequest.BodyPublishers.ofString(request.body(), StandardCharsets.UTF_8))
				.build();
		client().sendAsync(httpRequest, HttpResponse.BodyHandlers.ofString()).whenComplete((response, error) -> {
			if (error != null) {
				PeriScan.LOGGER.warn("PeriScan: could not send the webhook '{}': {}", webhook.name(), error.toString());
			} else if (response.statusCode() / 100 != 2) {
				PeriScan.LOGGER.warn("PeriScan: the webhook '{}' answered {}: {}", webhook.name(),
						response.statusCode(), abbreviate(response.body()));
			}
		});
	}

	private static String abbreviate(String text) {
		return text.length() > 300 ? text.substring(0, 300) + "..." : text;
	}
}
