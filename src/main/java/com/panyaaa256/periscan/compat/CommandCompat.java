package com.panyaaa256.periscan.compat;

import net.minecraft.commands.CommandSourceStack;
//? if >=1.21.11 {
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;
//?}
import net.minecraft.server.level.ServerPlayer;

/**
 * Server command calls whose shape differs between the Minecraft versions
 * this branch builds.
 */
public final class CommandCompat {
	private CommandCompat() {
	}

	/** Whether the command source has the permission level (0 to 4). */
	public static boolean hasLevel(CommandSourceStack source, int level) {
		//? if >=1.21.11 {
		return hasLevel(source.permissions(), level);
		//?} else
		//return source.hasPermission(level);
	}

	/** Whether the player has the permission level (0 to 4). */
	public static boolean hasLevel(ServerPlayer player, int level) {
		//? if >=1.21.11 {
		return hasLevel(player.permissions(), level);
		//?} else
		//return player.hasPermissions(level);
	}

	//? if >=1.21.11 {
	private static boolean hasLevel(PermissionSet permissions, int level) {
		return level <= 0 || permissions.hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(level)));
	}
	//?}
}
