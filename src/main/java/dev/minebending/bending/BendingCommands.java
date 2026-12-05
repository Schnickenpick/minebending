package dev.minebending.bending;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerPlayer;

/**
 * /bending choose <element> [players]   pick your element (others: ops only)
 * /bending clear [players]              lose your element
 * /bending info                         show your element, its moves and keys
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
                .append(Component.literal(". "))
                .append(Component.literal("/bending info").withStyle(ChatFormatting.UNDERLINE)
                        .withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/bending info"))))
                .append(Component.literal(" shows your moves.").withStyle(ChatFormatting.GRAY)));
        // big element-coloured title + a fitting sound, only for this player
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 40, 15));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(tagline(element)).withStyle(ChatFormatting.GRAY)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(capitalized(element) + "bender").withStyle(element.color(), ChatFormatting.BOLD)));
        p.connection.send(new ClientboundSoundPacket(chooseSound(element), SoundSource.PLAYERS, p.getX(), p.getY(), p.getZ(), 0.8f, 1.0f,
                p.getRandom().nextLong()));
    }

    private static String capitalized(Element e) {
        String id = e.getSerializedName();
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    private static String tagline(Element e) {
        return switch (e) {
            case EARTH -> "Stand your ground.";
            case FIRE -> "Fire is the element of power.";
            case AIR -> "Let go of your earthly tether.";
            case WATER -> "Water is the element of change.";
        };
    }

    private static Holder<SoundEvent> chooseSound(Element e) {
        return switch (e) {
            case EARTH -> BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.STONE_PLACE);
            case FIRE -> BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.FIRECHARGE_USE);
            case AIR -> BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.BREEZE_JUMP);
            case WATER -> BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.BUCKET_EMPTY);
        };
    }

    /** The moves of an element: name, VR gesture (short), default desktop key. */
    private static String[][] moves(Element e) {
        return switch (e) {
            case EARTH -> new String[][]{
                    {"Lift / throw", "point at earth, grip, pull up; punch to throw", "R"},
                    {"Drop", "let go of grip calmly", "X"},
                    {"Pillar", "grip, flick your hand up at the ground", "V"},
                    {"Wall", "both grips, sweep both hands up", "G"}};
            case FIRE -> new String[][]{
                    {"Fire blast", "grip and punch", "R"},
                    {"Flamethrower", "grip, arm out, hold steady", "hold X"},
                    {"Fire jets", "both grips, point both hands down", "hold V"},
                    {"Fire nova", "both grips, slam both hands down", "G"},
                    {"Lightning", "circle both hands apart, pull back, jab", "hold B + swirl mouse"}};
            case AIR -> new String[][]{
                    {"Air blast", "grip, shove your hand forward", "R"},
                    {"Air shield", "both grips, arms wide, hold still", "hold X"},
                    {"Air jump", "both grips, push both hands down fast", "V"},
                    {"Tornado", "both grips, sweep both hands sideways", "G"}};
            case WATER -> new String[][]{
                    {"Draw / throw", "one grip, point at water, pull up; punch to throw", "R"},
                    {"Water shield", "both grips, hands together", "hold X"},
                    {"Freeze", "both grips, slam both hands down", "V"},
                    {"Wave", "both grips, push both hands forward", "G"}};
        };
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
        if (e == null) {
            source.sendSuccess(() -> Component.literal("You don't bend. Press K or use /bending choose <earth|fire|air|water>."), false);
            return 1;
        }
        source.sendSuccess(() -> Component.literal("You bend ").append(Component.literal(e.getSerializedName()).withStyle(e.color()))
                .append(Component.literal(". VR: grip of an empty hand. Keys are defaults (Controls > Minebending).").withStyle(ChatFormatting.GRAY)), false);
        for (String[] m : moves(e)) {
            source.sendSuccess(() -> Component.literal(" " + m[0]).withStyle(e.color())
                    .append(Component.literal(" [" + m[2] + "] ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(m[1]).withStyle(ChatFormatting.GRAY)), false);
        }
        return 1;
    }
}
