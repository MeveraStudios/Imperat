package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Either;

/** Requires {@link QuadCoordArgumentType} to be registered for {@link QuadCoord}. */
@RootCommand("spawn")
public final class MultiTokenFlagCmd {

    @Execute
    public void spawn(
            BukkitCommandSource source,
            @Named("mob") @Suggest({"zombie", "pig"}) String mob,
            @Optional @Named("amount") @Suggest({"5", "64"}) Integer amount,
            @Flag("at") @Suggest({"10", "~"}) QuadCoord at,
            @Flag("to") @Suggest({"home", "20"}) Either<QuadCoord, String> to,
            @Switch("silent") boolean silent
    ) {
        source.reply("mob=" + mob + " amount=" + amount + " at=" + at + " to=" + to + " silent=" + silent);
    }
}
