package com.panyaaa256.periscan.server.hook;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * The situations of a watched profile the server config can attach tasks to.
 * Each fires once when the situation starts, not while it lasts.
 */
public enum Scene {
	/** No TNT was primed in the profile for the task's after_ticks, after some was. */
	TNT_STOPPED("tnt_stopped", true),
	/** TNT is primed again after tnt_stopped. */
	TNT_RESUMED("tnt_resumed", true),
	/** A cluster of obsidian formed from lava and water settled (see ObsidianClusters). */
	OBSIDIAN_APPEARED("obsidian_appeared", true),
	/** The profile's schematic was compared with the world, and every count is within verify.max. */
	VERIFY_PASSED("verify_passed", false),
	/** The profile's schematic was compared with the world, and some count is above verify.max. */
	VERIFY_FAILED("verify_failed", false),
	/** The profile's schematic could not be compared with the whole world (see {error}). */
	VERIFY_ERROR("verify_error", false);

	private final String id;
	private final boolean startsVerify;

	Scene(String id, boolean startsVerify) {
		this.id = id;
		this.startsVerify = startsVerify;
	}

	/** The name in the config and in the language keys. */
	public String id() {
		return id;
	}

	/**
	 * Whether the scene can be listed in verify.on. The verify scenes cannot,
	 * so a verify never starts another one.
	 */
	public boolean startsVerify() {
		return startsVerify;
	}

	/** The scene with the config name, or null. */
	public static Scene byId(String id) {
		for (Scene scene : values()) {
			if (scene.id.equals(id)) {
				return scene;
			}
		}
		return null;
	}

	/** The config names of all scenes, for warnings. */
	public static String ids() {
		return Arrays.stream(values()).map(Scene::id).collect(Collectors.joining(", "));
	}

	/** The language key of the scene's own message. */
	public String messageKey() {
		return "periscan.task." + id;
	}

	/** The language key of the scene's title (the Discord embed title). */
	public String titleKey() {
		return "periscan.task." + id + ".title";
	}
}
