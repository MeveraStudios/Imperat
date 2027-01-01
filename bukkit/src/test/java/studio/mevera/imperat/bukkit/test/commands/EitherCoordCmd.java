package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.arguments.Either;

/** Requires {@link QuadCoordArgumentType} to be registered for {@link QuadCoord}. */
@RootCommand("either")
public final class EitherCoordCmd {

    @SubCommand("last")
    public void last(BukkitCommandSource source, @Named("where") Either<QuadCoord, String> where) {
    }

    @SubCommand("then")
    public void then(
            BukkitCommandSource source,
            @Named("where") Either<QuadCoord, String> where,
            @Named("label") String label
    ) {
    }

    @Execute
    @SubCommand("opt")
    public void optional(
            BukkitCommandSource source,
            @Optional @Named("where") Either<QuadCoord, String> where,
            @Optional @Named("label") String label
    ) {
    }

    @SubCommand("wrap")
    public void wrapped(
            BukkitCommandSource source,
            @Named("where") java.util.Optional<Either<QuadCoord, String>> where,
            @Named("label") String label
    ) {
    }
}
