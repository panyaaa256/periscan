package com.panyaaa256.periscan.command;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.Screen;

import java.util.function.Supplier;

/**
 * Opens screens for the commands. They cannot open them directly (the chat
 * screen closes afterwards and would override it), so a screen opens on the
 * next tick without one.
 */
public final class ScreenScheduler {
	private static Supplier<Screen> scheduled;

	private ScreenScheduler() {
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (scheduled != null && client.gui.screen() == null) {
				Screen screen = scheduled.get();
				scheduled = null;
				client.gui.setScreen(screen);
			}
		});
	}

	static void open(Supplier<Screen> screen) {
		scheduled = screen;
	}
}
