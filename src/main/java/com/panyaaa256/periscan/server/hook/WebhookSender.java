package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;

import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/**
 * Sends webhooks in the background, so a slow or unreachable endpoint never
 * holds up the server thread. Failures are logged, reported to the caller
 * (on the HTTP client's thread) and not retried.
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

	/** @param onFailure gets what went wrong, on another thread */
	static void send(Webhook webhook, Map<String, String> vars, Consumer<String> onFailure) {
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
				// sendAsync wraps what went wrong, e.g. a ConnectException.
				Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
				PeriScan.LOGGER.warn("PeriScan: could not send the webhook '{}': {}", webhook.name(), cause.toString());
				onFailure.accept("could not send the webhook '" + webhook.name() + "': " + cause);
			} else if (response.statusCode() / 100 != 2) {
				PeriScan.LOGGER.warn("PeriScan: the webhook '{}' answered {}: {}", webhook.name(),
						response.statusCode(), abbreviate(response.body()));
				onFailure.accept("the webhook '" + webhook.name() + "' answered " + response.statusCode());
			}
		});
	}

	private static String abbreviate(String text) {
		return text.length() > 300 ? text.substring(0, 300) + "..." : text;
	}
}
