package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

/** The optional reason is an alternative to the flags behind the player. */
@RootCommand("ban")
public final class OptionalGreedyCmd {

    @Execute
    public void ban(
            BukkitCommandSource source,
            @Named("player") @Suggest({"bob", "ben"}) String player,
            @Optional @Named("reason") @Greedy @Suggest({"spam and eggs", "hacking"}) String reason,
            @Flag("days") @Suggest({"5", "50"}) Integer days,
            @Switch("silent") boolean silent
    ) {
        source.reply("player=" + player + " reason=" + reason + " days=" + days + " silent=" + silent);
    }
}
