package com.glisco.deathlog.server;

import me.lucko.fabric.api.permissions.v0.Permissions;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import java.util.function.Predicate;

/**
 * Checks permission nodes through fabric-permissions-api (v0), which keeps the
 * dotted node names (e.g. {@code deathlog.list}) used by existing setups.
 * Only touch this class when fabric-permissions-api-v0 is loaded.
 */
final class LegacyPermissions {

    private LegacyPermissions() {}

    static Predicate<CommandSourceStack> require(String node, PermissionLevel defaultLevel) {
        // Vanilla only accepts declarative requirements, so wrap the check in Fabric's custom predicate
        return PermissionPredicates.custom(context -> {
            CommandSourceStack source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
            if (source == null) return context.permissionLevel().isEqualOrHigherThan(defaultLevel);
            return Permissions.check(source, node, defaultLevel);
        }, false);
    }

    static boolean check(ServerPlayer player, String node, PermissionLevel defaultLevel) {
        return Permissions.check(player, node, defaultLevel);
    }
}
