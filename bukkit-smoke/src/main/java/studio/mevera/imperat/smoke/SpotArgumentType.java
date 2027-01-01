package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;

/** Reads any three words, also some that the block position of Minecraft refuses. */
final class SpotArgumentType extends SimpleArgumentType<BukkitCommandSource, Spot> {

    SpotArgumentType() {
        super(3);
        addStaticSuggestions("0", "64");
    }

    @Override
    public Spot parse(
            @NotNull CommandContext<BukkitCommandSource> context,
            @NotNull Argument<BukkitCommandSource> argument,
            @NotNull String input
    ) {
        return new Spot(input);
    }
}
