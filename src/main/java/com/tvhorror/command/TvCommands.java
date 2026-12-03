package com.tvhorror.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.tvhorror.block.TvBlockEntity;
import com.tvhorror.data.TvHorrorSettings;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/**
 * /tvhorror  or  /tvhorror help    list the commands
 * /tvhorror delay                 show the breakout delay
 * /tvhorror delay <seconds>       set how long a TV plays before the summon video starts (default 120)
 * /tvhorror play <url>            play any video on the TV you're looking at (or the nearest one)
 * /tvhorror trigger               start the summon video right now
 * /tvhorror off                   switch the TV off (only works before the summon video starts)
 * /tvhorror repair                fix a smashed TV
 * /tvhorror status                show what the TV is doing
 */
public final class TvCommands {
    private TvCommands() {}

    private static final SimpleCommandExceptionType NO_TV =
            new SimpleCommandExceptionType(Component.literal("No TV found. Look at one, or stand within 16 blocks of one."));

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("tvhorror")
                // Usable by everyone, so it works in single-player worlds without cheats.
                .executes(TvCommands::help)
                .then(Commands.literal("help").executes(TvCommands::help))
                .then(Commands.literal("delay")
                        .executes(ctx -> {
                            int s = TvHorrorSettings.get(ctx.getSource().getLevel()).delaySeconds();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "TVs play for " + s + " seconds before the summon video starts."), false);
                            return s;
                        })
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(0, 86400))
                                .executes(ctx -> {
                                    int s = IntegerArgumentType.getInteger(ctx, "seconds");
                                    TvHorrorSettings.get(ctx.getSource().getLevel()).setDelaySeconds(s);
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Breakout delay set to " + s + " seconds."), true);
                                    return s;
                                })))
                .then(Commands.literal("play")
                        .then(Commands.argument("url", StringArgumentType.greedyString())
                                .executes(ctx -> withTv(ctx, tv -> {
                                    String url = StringArgumentType.getString(ctx, "url");
                                    if (tv.playUrl(url)) {
                                        ctx.getSource().sendSuccess(() -> Component.literal("Now playing: " + url), true);
                                    } else {
                                        ctx.getSource().sendFailure(Component.literal("That TV isn't listening any more (" + tv.phase() + ")."));
                                    }
                                }))))
                .then(Commands.literal("trigger")
                        .executes(ctx -> withTv(ctx, tv -> {
                            tv.triggerNow();
                            ctx.getSource().sendSuccess(() -> Component.literal("Something is coming through."), true);
                        })))
                .then(Commands.literal("off")
                        .executes(ctx -> withTv(ctx, tv -> {
                            tv.forceOff();
                            ctx.getSource().sendSuccess(() -> Component.literal("TV: " + tv.phase()), true);
                        })))
                .then(Commands.literal("repair")
                        .executes(ctx -> withTv(ctx, tv -> {
                            tv.repair();
                            ctx.getSource().sendSuccess(() -> Component.literal("TV repaired."), true);
                        })))
                .then(Commands.literal("status")
                        .executes(ctx -> withTv(ctx, tv -> ctx.getSource().sendSuccess(() -> Component.literal(
                                "TV at " + tv.getBlockPos().toShortString() + ": " + tv.phase()
                                        + " (" + tv.ticks() / 20 + "s in this phase)"
                                        + (tv.url().isEmpty() ? ", no video set (static)" : ", video: " + tv.url())), false)))));
    }

    private static int help(CommandContext<CommandSourceStack> ctx) {
        String[] lines = {
                "\u00a74\u00a7lTV Horror\u00a7r  (look at a TV, or stand within 16 blocks of one)",
                "\u00a7e/tvhorror play <url>\u00a7r  play any video (YouTube, .mp4 link or file path)",
                "\u00a7e/tvhorror delay [seconds]\u00a7r  show/set how long until it comes through (default 120)",
                "\u00a7e/tvhorror trigger\u00a7r  make it come through now",
                "\u00a7e/tvhorror off\u00a7r  switch the TV off (only before the summon video)",
                "Crouch + right-click a TV with an empty hand to type in a video link.",
                "\u00a7e/tvhorror repair\u00a7r  fix a smashed TV",
                "\u00a7e/tvhorror status\u00a7r  what the TV is doing",
                "Right-click a TV to switch it on or off."
        };
        for (String l : lines) ctx.getSource().sendSuccess(() -> Component.literal(l), false);
        return 1;
    }

    private static int withTv(CommandContext<CommandSourceStack> ctx, Consumer<TvBlockEntity> action)
            throws CommandSyntaxException {
        TvBlockEntity tv = findTv(ctx.getSource());
        if (tv == null) throw NO_TV.create();
        action.accept(tv);
        return 1;
    }

    /** The TV the player is looking at (20 blocks), otherwise the nearest TV within 16 blocks. */
    private static TvBlockEntity findTv(CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        Entity e = src.getEntity();
        if (e != null) {
            HitResult hit = e.pick(20.0, 0f, false);
            if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK
                    && level.getBlockEntity(bhr.getBlockPos()) instanceof TvBlockEntity tv) {
                return tv;
            }
        }
        Vec3 p = src.getPosition();
        BlockPos center = BlockPos.containing(p);
        TvBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-16, -8, -16), center.offset(16, 8, 16))) {
            if (level.getBlockEntity(pos) instanceof TvBlockEntity tv) {
                double d = pos.distToCenterSqr(p);
                if (d < bestDist) {
                    bestDist = d;
                    best = tv;
                }
            }
        }
        return best;
    }
}
