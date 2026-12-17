package com.glisco.deathlog.server;

import com.glisco.deathlog.DeathLogCommon;
import com.glisco.deathlog.client.DeathInfo;
import com.glisco.deathlog.server.gui.DeathGui;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionLevel;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class DeathLogServer implements DedicatedServerModInitializer {

    private static final DynamicCommandExceptionType INVALID_INDEX = new DynamicCommandExceptionType(o -> Component.literal("No DeathInfo found for index " + o));
    private static final DynamicCommandExceptionType NO_PLAYER_FOR_PROFILE = new DynamicCommandExceptionType(o -> Component.literal("Player " + ((NameAndId) o).name() + " is not online"));
    private static final SimpleCommandExceptionType NO_DEATHS = new SimpleCommandExceptionType(Component.literal("No DeathInfo found"));

    private static ServerDeathLogStorage storage;

    @Override
    public void onInitializeServer() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            storage = new ServerDeathLogStorage(server.registryAccess());
            DeathLogCommon.setStorage(storage);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(literal("deathlog").then(literal("list").requires(hasPermission("deathlog.list"))
                    .then(createProfileArgument().executes(context -> executeList(context, null))
                        .then(argument("search_term", StringArgument.string())
                            .executes(context -> executeList(context, StringArgument.getString(context, "search_term"))))))
                .then(literal("view").requires(hasPermission("deathlog.view")).then(createProfileArgument()
                    .then(
                        argument("index", IntegerArgument.integer(0)).executes(context -> executeView(context, deathInfos -> IntegerArgument.getInteger(context, "index"), INVALID_INDEX::create))
                    ).then(
                        literal("latest").executes(context -> executeView(context, deathInfos -> deathInfos.size() - 1, index -> NO_DEATHS.create()))
                    )
                )).then(literal("restore").requires(hasPermission("deathlog.restore")).then(createProfileArgument().then(argument("index", IntegerArgument.integer()).executes(context -> {
                    int index = IntegerArgument.getInteger(context, "index");
                    return executeRestore(context, index);
                })).then(literal("latest").executes(DeathLogServer::executeRestoreLatest)))));
        });

    }

    private int executeView(CommandContext<CommandSourceStack> context, Function<List<DeathInfo>, Integer> indexProvider, Function<Integer, CommandSyntaxException> exceptionProvider) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        NameAndId profile = getProfile(context);
        List<DeathInfo> deathInfoList = storage.getDeathInfoList(profile.id());
        final int index = indexProvider.apply(deathInfoList);
        if (deathInfoList.isEmpty() || index > deathInfoList.size() - 1) throw exceptionProvider.apply(index);

        DeathGui gui = new DeathGui(player, storage, profile, index);
        gui.open();
        return 1;
    }

    private int executeList(CommandContext<CommandSourceStack> context, @Nullable String filter) throws CommandSyntaxException {
        var profile = getProfile(context);

        var deathInfoList = DeathLogServer.getStorage().getDeathInfoList(profile.id());
        if (filter != null)
            deathInfoList = deathInfoList.stream().filter(info -> info.createSearchString().contains(filter.toLowerCase())).toList();

        final var infoListSize = deathInfoList.size();
        for (int i = 0; i < infoListSize; i++) {
            DeathInfo deathInfo = deathInfoList.get(i);
            var leftText = deathInfo.getLeftColumnText().iterator();
            var rightText = deathInfo.getRightColumnText().iterator();

            int idx = i;

            context.getSource().sendSuccess(() -> Component.literal(""), false);
            context.getSource().sendSuccess(() -> Component.literal("§7-- §aBegin §bDeath Info Entry [" + idx + "]§7--"), false);
            while (leftText.hasNext()) {
                context.getSource().sendSuccess(() -> ((MutableComponent) leftText.next()).append(Component.literal(": ")).append(((MutableComponent) rightText.next()).withStyle(ChatFormatting.WHITE)), false);
            }
            context.getSource().sendSuccess(() -> Component.literal("§7-- §cEnd §bDeath Info Entry [" + idx + "]§7--"), false);
        }

        if (infoListSize > 0) context.getSource().sendSuccess(() -> Component.literal(""), false);
        context.getSource().sendSuccess(() -> Component.literal("Queried §b" + infoListSize + "§r death info entries for player ").append("§b" + profile.name()), false);

        return infoListSize;
    }

    private static Predicate<CommandSourceStack> hasPermission(String node) {
        return DeathLogCommon.usePermissions()
            ? LegacyPermissions.require(node, PermissionLevel.OWNERS)
            : PermissionPredicates.require(toIdentifier(node), PermissionLevel.OWNERS);
    }

    public static boolean hasPermission(ServerPlayer player, String node) {
        return DeathLogCommon.usePermissions()
            ? LegacyPermissions.check(player, node, PermissionLevel.OWNERS)
            : player.checkPermission(toIdentifier(node), PermissionLevel.OWNERS);
    }

    // "deathlog.list" -> "deathlog:list", for Fabric's permission API
    private static Identifier toIdentifier(String node) {
        int separator = node.indexOf('.');
        return Identifier.fromNamespaceAndPath(node.substring(0, separator), node.substring(separator + 1));
    }

    private static int executeRestoreLatest(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        restore(context, deathInfos -> deathInfos.size() - 1, index -> NO_DEATHS.create());
        return 0;
    }

    private static int executeRestore(CommandContext<CommandSourceStack> context, int index) throws CommandSyntaxException {
        restore(context, deathInfos -> index, INVALID_INDEX::create);
        return 0;
    }

    private static void restore(CommandContext<CommandSourceStack> context, Function<List<DeathInfo>, Integer> indexProvider, Function<Integer, CommandSyntaxException> exceptionProvider) throws CommandSyntaxException {
        final var targetProfile = getProfile(context);
        final var deathInfoList = DeathLogServer.getStorage().getDeathInfoList(targetProfile.id());

        final var targetPlayer = context.getSource().getServer().getPlayerList().getPlayer(targetProfile.id());
        if (targetPlayer == null) throw NO_PLAYER_FOR_PROFILE.create(targetProfile);

        final int index = indexProvider.apply(deathInfoList);
        if (deathInfoList.isEmpty() || index > deathInfoList.size() - 1) throw exceptionProvider.apply(index);

        deathInfoList.get(index).restore(targetPlayer);
    }

    private static NameAndId getProfile(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var profileArgument = GameProfileArgument.getGameProfiles(context, "player");
        return profileArgument.iterator().next();
    }

    private static RequiredArgumentBuilder<CommandSourceStack, GameProfileArgument.Result> createProfileArgument() {
        return argument("player", GameProfileArgument.gameProfile()).suggests(SuggestionProviders.serverOnly((server, context, builder) -> {
            String remaining = builder.getRemainingLowerCase();
            server.getPlayerList().getPlayers().stream()
                .map(Player::getScoreboardName)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(remaining))
                .forEach(builder::suggest);
            return builder.buildFuture();
        }));
    }

    public static ServerDeathLogStorage getStorage() {
        return storage;
    }
}
