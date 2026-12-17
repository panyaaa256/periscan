package com.panyaaa256.periscan.server;

import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Like LevelChunkMixinTest: a mixin whose target is missing in this version fails here. */
class MinecraftServerMixinTest {
	@Test
	void chunkLoadFailuresAreHooked() {
		assertHooked("periscan$onChunkLoadFailure");
	}

	@Test
	void pausingWhenEmptyIsHooked() {
		assertHooked("periscan$keepAwakeForSharedScans");
	}

	private static void assertHooked(String handler) {
		boolean hooked = Arrays.stream(MinecraftServer.class.getDeclaredMethods())
				.map(Method::getName)
				.anyMatch(name -> name.contains(handler));
		assertTrue(hooked, "MinecraftServerMixin was not applied to MinecraftServer: " + handler);
	}
}
