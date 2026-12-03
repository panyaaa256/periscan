package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Field;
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
	 * @param counts the mismatch counts (see {@link VerifyCondition#COUNTS}), plus
	 *               "unloaded" and "ungenerated" chunks
	 * @param error  why the verify could not be done or is incomplete, or null
	 */
	record Outcome(Map<String, Integer> counts, String error) {
		static Outcome failed(String error) {
			return new Outcome(Map.of(), error);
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
	}

	private static Api api;
	private static String unavailable;
	private static boolean looked;

	private ServuxVerify() {
	}

	/**
	 * Starts verifying the named placement. The callback runs exactly once,
	 * on the server thread: right away when the verify cannot start, or when
	 * Servux has walked the placement.
	 *
	 * @param owner Servux runs one verify per owner at a time; one per profile
	 */
	static void start(MinecraftServer server, String placementName, UUID owner, Consumer<Outcome> done) {
		Api api = api();
		if (api == null) {
			done.accept(Outcome.failed(unavailable));
			return;
		}
		Object session;
		try {
			if (!(boolean) api.interopEnabled.invoke(api.provider)) {
				done.accept(Outcome.failed("Servux's Syncmatica interop (verify_syncmatica_interop) is off"));
				return;
			}
			Object info = api.findPlacement.invoke(api.bridge, server, placementName);
			if (info == null) {
				done.accept(Outcome.failed("there is no Syncmatica placement named \"" + placementName + "\""));
				return;
			}
			ServerLevel level = (ServerLevel) api.getLevel.invoke(api.bridge, server, info);
			if (level == null) {
				done.accept(Outcome.failed("the dimension of the placement \"" + placementName + "\" is not loaded"));
				return;
			}
			Object placement = api.loadPlacement.invoke(api.bridge, info);
			if (placement == null) {
				done.accept(Outcome.failed("the schematic of the placement \"" + placementName + "\" could not be loaded"));
				return;
			}
			// The server's own source: Servux lets the console verify. Its messages are not needed.
			CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
			Consumer<Object> onComplete = finished -> done.accept(outcomeOf(api, finished));
			session = api.startVerify.invoke(api.provider, level, placement, null, owner, source, onComplete);
		} catch (ReflectiveOperationException | RuntimeException e) {
			PeriScan.LOGGER.error("PeriScan: verifying \"{}\" with Servux failed", placementName, e);
			done.accept(Outcome.failed("Servux failed: " + e));
			return;
		}
		if (session == null) {
			done.accept(Outcome.failed("Servux refused to start: a verify of this profile is still running, "
					+ "or the server lacks the permission Servux asks for"));
		}
	}

	private static Outcome outcomeOf(Api api, Object session) {
		try {
			String state = ((Enum<?>) api.getState.invoke(session)).name();
			if (state.equals("CANCELLED") || state.equals("FAILED")) {
				return Outcome.failed("the verify was " + state.toLowerCase());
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
						+ " ungenerated chunks of the placement were not verified");
			}
			return new Outcome(counts, null);
		} catch (ReflectiveOperationException | RuntimeException e) {
			PeriScan.LOGGER.error("PeriScan: reading the Servux verify result failed", e);
			return Outcome.failed("reading the Servux result failed: " + e);
		}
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
			api = found;
			PeriScan.LOGGER.info("PeriScan: verify actions use Servux's server side verify");
		} catch (ReflectiveOperationException | RuntimeException e) {
			unavailable = "this Servux has no server side verify of Syncmatica placements";
			PeriScan.LOGGER.warn("PeriScan: {}: {}", unavailable, e.toString());
		}
		return api;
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
