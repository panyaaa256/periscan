package com.panyaaa256.periscan.server.hook;

/**
 * The situations of a watched profile the server config can attach tasks to.
 * Each fires once when the situation starts, not while it lasts.
 */
public enum Scene {
	/** No TNT was primed in the profile for the task's after_seconds, after some was. */
	TNT_STOPPED("tnt_stopped"),
	/** TNT is primed again after tnt_stopped. */
	TNT_RESUMED("tnt_resumed"),
	/** A cluster of obsidian formed from lava and water settled (see ObsidianClusters). */
	OBSIDIAN_APPEARED("obsidian_appeared");

	private final String id;

	Scene(String id) {
		this.id = id;
	}

	/** The name in the config and in the language keys. */
	public String id() {
		return id;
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

	/** The language key of the scene's own message. */
	public String messageKey() {
		return "periscan.task." + id;
	}

	/** The language key of the scene's title (the Discord embed title). */
	public String titleKey() {
		return "periscan.task." + id + ".title";
	}
}
