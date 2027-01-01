package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;

/**
 * The parser takes the flags of the subcommand before its name too. Requires {@link QuadCoordArgumentType} to be
 * registered for {@link QuadCoord}.
 */
@RootCommand("area")
public final class MultiTokenSubcommandFlagCmd {

    @Execute
    public void area(BukkitCommandSource source, @Switch("silent") boolean silent) {
    }

    @SubCommand("make")
    public static final class Make {

        @Execute
        public void make(
                BukkitCommandSource source,
                @Optional @Named("name") String name,
                @Flag("corner") QuadCoord corner,
                @Switch("silent") boolean silent
        ) {
            source.reply("name=" + name + " corner=" + corner + " silent=" + silent);
        }
    }
}
