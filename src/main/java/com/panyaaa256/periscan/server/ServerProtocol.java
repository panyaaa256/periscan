package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.network.ProtocolPayload;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;

/** Tells each client with PeriScan the version of the server's payloads (see {@link ProtocolPayload}). */
public final class ServerProtocol {
	private ServerProtocol() {
	}

	public static void init() {
		ServerConfigurationConnectionEvents.CONFIGURE.register((listener, server) -> {
			if (ServerConfigurationNetworking.canSend(listener, ProtocolPayload.TYPE)) {
				ServerConfigurationNetworking.send(listener, new ProtocolPayload(ProtocolPayload.VERSION));
			}
		});
	}
}
