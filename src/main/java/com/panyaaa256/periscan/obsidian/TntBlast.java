package com.panyaaa256.periscan.obsidian;

/**
 * Where a world eater's TNT explodes and how deep its blast reaches, from
 * vanilla's TNT and explosion rules.
 *
 * <p>The eater drops primed TNT from above the plane it digs. The TNT falls
 * freely for its whole fuse and explodes in the air, so the explosion is
 * always the same height above the plane. Heights here are measured from the
 * plane's top surface (the top of its highest layer); layers are counted
 * downward from the plane's highest layer, which is layer 0.
 */
public final class TntBlast {
	// Explosion power of TNT.
	private static final float POWER = 4.0F;
	// Fuse of TNT primed by a block (a duper, a dispenser, redstone).
	private static final int FUSE_TICKS = 80;
	// The explosion happens at getY(0.0625) of the 0.98-high entity.
	private static final double EXPLOSION_OFFSET = 0.98 * 0.0625;
	// Highest strength a ray can start with: POWER * (0.7 + 0.6 * random), random < 1.
	private static final float MAX_RAY_STRENGTH = POWER * 1.3F;
	// How far a ray moves per step, and the strength it loses per step on top of what blocks take.
	private static final double RAY_STEP = 0.3;
	private static final float STEP_LOSS = 0.22500001F;

	/** Deepest layer the result of {@link #deepestLayer} can be. */
	public static final int MAX_LAYER = 14;

	private TntBlast() {
	}

	/**
	 * How far TNT primed in place falls before it explodes: it starts with an
	 * upward speed of 0.2 and falls under gravity (0.04 per tick) with drag
	 * (0.98 per tick) for its whole fuse.
	 */
	public static double fallDistance() {
		double y = 0;
		double vy = 0.2;
		for (int tick = 0; tick < FUSE_TICKS; tick++) {
			vy -= 0.04;
			y += vy;
			vy *= 0.98;
		}
		return -y;
	}

	/**
	 * Height of the explosion above the plane's top surface, for TNT primed at
	 * the given height above it (the TNT block's bottom). TNT primed lower
	 * than {@link #fallDistance} lands on the plane before its fuse runs out,
	 * and explodes from there.
	 */
	public static double explosionHeight(double primedHeight) {
		return Math.max(primedHeight - fallDistance(), 0.0) + EXPLOSION_OFFSET;
	}

	/**
	 * The deepest layer whose blocks of the given explosion resistance the
	 * blast can break, or -1 for none. Counts the strongest ray straight down,
	 * with every layer above already open: an upper bound, as the layers above
	 * may still stand and rays to the side travel farther.
	 *
	 * @param height     the explosion's height above the plane's top surface
	 * @param resistance the block's explosion resistance
	 */
	public static int deepestLayer(double height, float resistance) {
		float blockLoss = blockLoss(resistance);
		int deepest = -1;
		for (int layer = 0; layer <= MAX_LAYER; layer++) {
			// Layer n spans the heights [-n - 1, -n). The first step inside it is the
			// first one below its top; every step before was through open layers.
			int steps = (int) Math.floor((height + layer) / RAY_STEP) + 1;
			if (height - steps * RAY_STEP >= -layer) {
				steps++;
			}
			float strength = MAX_RAY_STRENGTH - steps * STEP_LOSS - blockLoss;
			if (strength <= 0) {
				break;
			}
			deepest = layer;
		}
		return deepest;
	}

	/**
	 * Whether any TNT blast can break a block of the given explosion
	 * resistance: whether the strongest ray, where it starts (in the block the
	 * TNT explodes in, before any step), has strength left once the block has
	 * taken its share. Rays start weaker than {@link #MAX_RAY_STRENGTH}, so a
	 * block taking all of it is never broken.
	 */
	public static boolean canEverBreak(float resistance) {
		return MAX_RAY_STRENGTH - blockLoss(resistance) > 0;
	}

	/** Strength a ray loses to a block of the given explosion resistance at each step inside it. */
	private static float blockLoss(float resistance) {
		return (resistance + 0.3F) * 0.3F;
	}
}
