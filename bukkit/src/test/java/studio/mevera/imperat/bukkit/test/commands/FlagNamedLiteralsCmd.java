package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;

/** Subcommands named like the nodes flags are built from, or like the argument beside them. */
@RootCommand("literals")
public final class FlagNamedLiteralsCmd {

    @Execute
    public void root(
            BukkitCommandSource source,
            @Optional @Named("item") String item,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand({"switch", "switch_2"})
    public void literal(
            BukkitCommandSource source,
            @Named("name") String name,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand({"set", "flag"})
    public void alias(
            BukkitCommandSource source,
            @Named("name") String name,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("item")
    public void namedLikeTheArgument(
            BukkitCommandSource source,
            @Named("name") String name,
            @Flag("amount") Integer amount,
            @Switch("silent") boolean silent
    ) {
    }
}
