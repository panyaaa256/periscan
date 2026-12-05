package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Verifies Syncmatica placements with the server side verify of Servux
 * (panyaaa256's fork, which can verify without a player online).
 * <p>
 * Reached by reflection: the fork is not published where the build could get
 * it, and Servux is optional. The API is looked up once; if it is not there
 * (Servux missing, or a Servux without the server side verify), every verify
 * ends with an error saying so.
 */
final class ServuxVerify {
	/**
	 * How a verify ended.
	 *
	 * @param counts    the mismatch counts (see {@link VerifySettings#COUNTS}), plus
	 *                  "unloaded" and "ungenerated" chunks
	 * @param error     why the verify could not be done or is incomplete, or null
	 * @param cancelled whether the session was cancelled (e.g. the server is stopping):
	 *                  there is no result, and nothing went wrong to report
	 */
	record Outcome(Map<String, Integer> counts, String error, boolean cancelled) {
		static final Outcome CANCELLED = new Outcome(Map.of(), null, true);

		static Outcome failed(String error) {
			return new Outcome(Map.of(), error, false);
		}
	}

	private static final class Api {
		Object provider;
		Method interopEnabled;
		Object bridge;
		Method findPlacement;
		Method getLevel;
		Method loadPlacement;
		Method startVerify;
		Method getResult;
		Method getState;
		Method getCategoryCount;
		Method getUnloadedChunks;
		Method getUngeneratedChunks;
		Class<? extends Enum> mismatchType;
		// Servux's chunk_walk_force_load_chunks and chunk_walk_generate_missing_chunks, or null if
		// this Servux lacks them.
		Object forceLoadSetting;
		Object generateSetting;
		Method getValue;
		Method setValue;
	}

	private static Api api;
	private static String unavailable;
	private static boolean looked;

	private ServuxVerify() {
	}

	/**
	 * Starts verifying the named placement. The callback runs exactly once:
	 * right away when the verify cannot start, or when Servux ends the session,
	 * from inside Servux and maybe not on the server thread. So it must only
	 * hand the outcome over (see WatchManager), not act on it.
	 * <p>
	 * WatchManager runs at most one verify per watched profile. Each still gets
	 * an owner of its own, so that a verify still running for a watch that was
	 * replaced (its profile turned off and on again) does not stop the new
	 * watch's verify: Servux runs one verify per owner.
	 *
	 * @param settings whether to load and generate the placement's chunks (null leaves it to Servux)
	 */
	static void start(MinecraftServer server, String placementName, VerifySettings settings, Consumer<Outcome> done) {
		String error = begin(server, placementName, settings, done);
		if (error != null) {
			done.accept(Outcome.failed(error));
		}
	}

	/**
	 * Asks Servux to verify.
	 *
	 * @return why it could not start, or null once Servux has it
	 */
	private static String begin(MinecraftServer server, String placementName, VerifySettings settings,
			Consumer<Outcome> done) {
		Api api = api();
		if (api == null) {
			return unavailable;
		}
		try {
			if (!(boolean) api.interopEnabled.invoke(api.provider)) {
				return "Servux's Syncmatica interop (verify_syncmatica_interop) is off";
			}
			Object info = api.findPlacement.invoke(api.bridge, server, placementName);
			if (info == null) {
				return "there is no Syncmatica placement named \"" + placementName + "\"";
			}
			ServerLevel level = (ServerLevel) api.getLevel.invoke(api.bridge, server, info);
			if (level == null) {
				return "the dimension of the placement \"" + placementName + "\" is not loaded";
			}
			Object placement = api.loadPlacement.invoke(api.bridge, info);
			if (placement == null) {
				return "the schematic of the placement \"" + placementName + "\" could not be loaded";
			}
			// The server's own source: Servux lets the console verify. Its messages are not needed.
			CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
			// outcomeOf does not throw, and done only hands the outcome over.
			Consumer<Object> onComplete = finished -> done.accept(outcomeOf(api, finished));
			Object session = startVerify(api, settings, level, placement, source, onComplete);
			if (session == null) {
				// The owner is fresh, so not a verify already running.
				return "Servux refused to start the verify: the server console lacks the permission for verify, "
						+ "or this Servux is too old to verify from the console";
			}
			return null;
		} catch (ReflectiveOperationException | RuntimeException e) {
			PeriScan.LOGGER.error("PeriScan: verifying \"{}\" with Servux failed", placementName, e);
			return "Servux failed: " + reason(e);
		}
	}

	/**
	 * Calls Servux's startVerify with its chunk settings as the config asks.
	 * startVerify reads them once, when it makes the verify's chunk loader, on
	 * this (the server) thread; they are put back right after, so Servux's own
	 * settings, and every other chunk walk, are left as they were.
	 */
	private static Object startVerify(Api api, VerifySettings settings, ServerLevel level, Object placement,
			CommandSourceStack source, Consumer<Object> onComplete) throws ReflectiveOperationException {
		boolean override = settings.loadChunks() != null || settings.generateChunks() != null;
		if (override && api.forceLoadSetting == null) {
			PeriScan.LOGGER.warn("PeriScan: this Servux has no chunk_walk_force_load_chunks or "
					+ "chunk_walk_generate_missing_chunks; verify.load_chunks and verify.generate_chunks are ignored");
			override = false;
		}
		if (!override) {
			return api.startVerify.invoke(api.provider, level, placement, null, UUID.randomUUID(), source, onComplete);
		}
		Object loadBefore = api.getValue.invoke(api.forceLoadSetting);
		Object generateBefore = api.getValue.invoke(api.generateSetting);
		try {
			if (settings.loadChunks() != null) {
				api.setValue.invoke(api.forceLoadSetting, settings.loadChunks());
			}
			if (settings.generateChunks() != null) {
				api.setValue.invoke(api.generateSetting, settings.generateChunks());
			}
			return api.startVerify.invoke(api.provider, level, placement, null, UUID.randomUUID(), source, onComplete);
		} finally {
			api.setValue.invoke(api.forceLoadSetting, loadBefore);
			api.setValue.invoke(api.generateSetting, generateBefore);
		}
	}

	private static Outcome outcomeOf(Api api, Object session) {
		try {
			String state = ((Enum<?>) api.getState.invoke(session)).name();
			if (state.equals("CANCELLED")) {
				return Outcome.CANCELLED;
			}
			if (state.equals("FAILED")) {
				return Outcome.failed("Servux could not finish the verify");
			}
			Object result = api.getResult.invoke(session);
			Map<String, Integer> counts = new HashMap<>();
			int wrongBlock = count(api, result, "WRONG_BLOCK");
			int wrongState = count(api, result, "WRONG_STATE");
			int missing = count(api, result, "MISSING");
			int extra = count(api, result, "EXTRA");
			counts.put("missing", missing);
			counts.put("extra", extra);
			counts.put("wrong_block", wrongBlock);
			counts.put("wrong_state", wrongState);
			counts.put("wrong", wrongBlock + wrongState);
			counts.put("mismatches", missing + extra + wrongBlock + wrongState);
			int unloaded = (int) api.getUnloadedChunks.invoke(result);
			int ungenerated = (int) api.getUngeneratedChunks.invoke(result);
			counts.put("unloaded", unloaded);
			counts.put("ungenerated", ungenerated);
			if (unloaded > 0 || ungenerated > 0) {
				// The counts miss those chunks, so they cannot be trusted for the condition.
				return new Outcome(counts, unloaded + " unloaded and " + ungenerated
						+ " ungenerated chunks of the placement were not verified", false);
			}
			return new Outcome(counts, null, false);
		} catch (ReflectiveOperationException | RuntimeException e) {
			PeriScan.LOGGER.error("PeriScan: reading the Servux verify result failed", e);
			return Outcome.failed("reading the Servux result failed: " + reason(e));
		}
	}

	/** What went wrong: the exception Servux threw, rather than the reflection's wrapper of it. */
	private static String reason(Exception e) {
		return e instanceof InvocationTargetException wrapper && wrapper.getCause() != null
				? wrapper.getCause().toString() : e.toString();
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static int count(Api api, Object result, String type) throws ReflectiveOperationException {
		return (int) api.getCategoryCount.invoke(result, Enum.valueOf((Class) api.mismatchType, type));
	}

	/** The Servux API, looked up on first use; null with {@link #unavailable} set when it is missing. */
	@SuppressWarnings("unchecked")
	private static synchronized Api api() {
		if (looked) {
			return api;
		}
		looked = true;
		if (!FabricLoader.getInstance().isModLoaded("servux")) {
			unavailable = "Servux is not installed on the server";
			return null;
		}
		try {
			Api found = new Api();
			Class<?> providerClass = Class.forName("fi.dy.masa.servux.dataproviders.LitematicsDataProvider");
			found.provider = staticField(providerClass, "INSTANCE");
			found.interopEnabled = providerClass.getMethod("isSyncmaticaInteropEnabled");
			found.startVerify = method(providerClass, "startVerify", 6);

			Class<?> bridgeClass = Class.forName("fi.dy.masa.servux.interop.SyncmaticaBridge");
			found.bridge = staticField(bridgeClass, "INSTANCE");
			found.findPlacement = method(bridgeClass, "findPlacement", 2);
			found.getLevel = method(bridgeClass, "getLevel", 2);
			found.loadPlacement = method(bridgeClass, "loadPlacement", 1);

			Class<?> sessionClass = Class.forName("fi.dy.masa.servux.schematic.verifier.VerifySession");
			found.getResult = sessionClass.getMethod("getResult");
			found.getState = sessionClass.getMethod("getState");

			Class<?> resultClass = Class.forName("fi.dy.masa.servux.schematic.verifier.VerifyResult");
			found.mismatchType = (Class<? extends Enum>) Class.forName("fi.dy.masa.servux.schematic.verifier.VerifyMismatchType");
			found.getCategoryCount = resultClass.getMethod("getCategoryCount", found.mismatchType);
			found.getUnloadedChunks = resultClass.getMethod("getUnloadedChunks");
			found.getUngeneratedChunks = resultClass.getMethod("getUngeneratedChunks");
			findChunkSettings(found, providerClass);
			api = found;
			PeriScan.LOGGER.info("PeriScan: verify actions use Servux's server side verify");
		} catch (ReflectiveOperationException | RuntimeException e) {
			unavailable = "this Servux has no server side verify of Syncmatica placements";
			PeriScan.LOGGER.warn("PeriScan: {}: {}", unavailable, e.toString());
		}
		return api;
	}

	/** Servux's chunk settings, which a Servux without them simply lacks. */
	private static void findChunkSettings(Api found, Class<?> providerClass) {
		try {
			Object forceLoad = providerClass.getField("chunkWalkForceLoadChunks").get(found.provider);
			Object generate = providerClass.getField("chunkWalkGenerateMissingChunks").get(found.provider);
			Class<?> settingClass = Class.forName("fi.dy.masa.servux.settings.IServuxSetting");
			Method getValue = settingClass.getMethod("getValue");
			// Without the callback: nothing is saved or announced, and the old value is put back right after.
			Method setValue = settingClass.getMethod("setValueNoCallback", Object.class);
			found.forceLoadSetting = forceLoad;
			found.generateSetting = generate;
			found.getValue = getValue;
			found.setValue = setValue;
		} catch (ReflectiveOperationException | RuntimeException e) {
			PeriScan.LOGGER.warn("PeriScan: this Servux has no chunk_walk settings to load or generate chunks with: {}",
					e.toString());
		}
	}

	private static Object staticField(Class<?> owner, String name) throws ReflectiveOperationException {
		Field field = owner.getField(name);
		return field.get(null);
	}

	/** The public method with the name and number of parameters; there must be exactly one. */
	private static Method method(Class<?> owner, String name, int parameters) throws NoSuchMethodException {
		Method found = null;
		for (Method method : owner.getMethods()) {
			if (method.getName().equals(name) && method.getParameterCount() == parameters) {
				if (found != null) {
					throw new NoSuchMethodException(owner.getName() + "." + name + " is overloaded");
				}
				found = method;
			}
		}
		if (found == null) {
			throw new NoSuchMethodException(owner.getName() + "." + name + " with " + parameters + " parameters");
		}
		return found;
	}
}
