package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.exception.CommandException;

/** Reads {@code <x> <y> <z>}. */
final class OffsetArgumentType extends SimpleArgumentType<BukkitCommandSource, Offset> {

    OffsetArgumentType() {
        super(3);
    }

    @Override
    public Offset parse(
            @NotNull CommandContext<BukkitCommandSource> context,
            @NotNull Argument<BukkitCommandSource> argument,
            @NotNull String input
    ) throws CommandException {
        String[] parts = input.split(" ");
        if (parts.length != 3) {
            throw new CommandException("Expected '<x> <y> <z>' but got '" + input + "'");
        }
        try {
            return new Offset(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
        } catch (NumberFormatException e) {
            throw new CommandException("Expected three numbers but got '" + input + "'");
        }
    }
}
