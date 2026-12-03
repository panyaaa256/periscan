package com.panyaaa256.periscan.compat;

import net.minecraft.commands.CommandSourceStack;
//? if >=1.21.11
import net.minecraft.commands.Commands;

import java.util.function.Predicate;

/**
 * Server command calls whose shape differs between the Minecraft versions
 * this branch builds.
 */
public final class CommandCompat {
	private CommandCompat() {
	}

	/**
	 * Allows game masters (permission level 2, as for /gamerule); permission
	 * levels became permission sets in 1.21.11.
	 */
	public static final Predicate<CommandSourceStack> GAMEMASTERS =
			//? if >=1.21.11 {
			Commands.hasPermission(Commands.LEVEL_GAMEMASTERS);
			//?} else
			//source -> source.hasPermission(2);
}
