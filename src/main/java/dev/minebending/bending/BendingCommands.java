package dev.minebending.bending;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /bending choose <element> [players]   pick your element (others: ops only)
 * /bending clear [players]              lose your element
 * /bending info                         show your element
 */
public final class BendingCommands {
    private BendingCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("bending")
                .then(Commands.literal("choose")
                        .then(Commands.argument("element", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(Element.values()).map(Element::getSerializedName), b))
                                .executes(ctx -> choose(ctx, List.of(ctx.getSource().getPlayerOrException())))
                                .then(Commands.argument("players", EntityArgument.players())
                                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                        .executes(ctx -> choose(ctx, EntityArgument.getPlayers(ctx, "players"))))))
                .then(Commands.literal("clear")
                        .executes(ctx -> clear(ctx.getSource(), List.of(ctx.getSource().getPlayerOrException())))
                        .then(Commands.argument("players", EntityArgument.players())
                                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                                .executes(ctx -> clear(ctx.getSource(), EntityArgument.getPlayers(ctx, "players")))))
                .then(Commands.literal("info")
                        .executes(ctx -> info(ctx.getSource()))));
    }

    /** Make {@code p} a bender of {@code element} (command and element screen). */
    public static void setElement(ServerPlayer p, Element element) {
        p.setAttached(BendingAttachments.ELEMENT, element);
        Cooldowns.clear(p.getUUID());
        p.sendSystemMessage(Component.literal("You are now a" + (element == Element.AIR || element == Element.EARTH ? "n " : " "))
                .append(Component.literal(element.getSerializedName() + "bender").withStyle(element.color()))
                .append(Component.literal(".")));
    }

    private static int choose(CommandContext<CommandSourceStack> ctx, Collection<ServerPlayer> players) throws CommandSyntaxException {
        String id = StringArgumentType.getString(ctx, "element");
        Element element = Element.byId(id);
        if (element == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown element '" + id + "'. Choose earth, fire, air or water."));
            return 0;
        }
        for (ServerPlayer p : players) setElement(p, element);
        if (players.size() > 1 || !players.contains(ctx.getSource().getPlayer())) {
            ctx.getSource().sendSuccess(() -> Component.literal("Set " + players.size() + " player(s) to " + element.getSerializedName()), true);
        }
        return players.size();
    }

    private static int clear(CommandSourceStack source, Collection<ServerPlayer> players) {
        for (ServerPlayer p : players) {
            p.removeAttached(BendingAttachments.ELEMENT);
            p.sendSystemMessage(Component.literal("You can no longer bend."));
        }
        return players.size();
    }

    private static int info(CommandSourceStack source) throws CommandSyntaxException {
        Element e = BendingAttachments.element(source.getPlayerOrException());
        source.sendSuccess(() -> e == null
                ? Component.literal("You don't bend. Use /bending choose <earth|fire|air|water>.")
                : Component.literal("You bend ").append(Component.literal(e.getSerializedName()).withStyle(e.color())), false);
        return 1;
    }
}
