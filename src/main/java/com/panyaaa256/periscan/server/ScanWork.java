package com.panyaaa256.periscan.server;

import net.minecraft.server.MinecraftServer;

/** Scanning the server does a little of each tick: a player's scan or a shared scan (see ServerScanManager). */
interface ScanWork {
	/** Whether there is nothing to scan or work out until something changes. */
	boolean done();

	/**
	 * Scans until there is nothing left to do right now or System.nanoTime()
	 * reaches the deadline.
	 *
	 * @return the number of chunks scanned
	 */
	int scanSome(MinecraftServer server, long deadline);
}
