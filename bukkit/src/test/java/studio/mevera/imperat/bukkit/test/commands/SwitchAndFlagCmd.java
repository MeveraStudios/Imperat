package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

@RootCommand("swflag")
public class SwitchAndFlagCmd {

    @Execute
    public void give(
            BukkitCommandSource source,
            @Named("item") @Suggest({"apple", "stone"}) String item,
            @Optional @Named("target") @Suggest("steve") String target,
            @Flag("amount") @Suggest({"1", "64"}) Integer amount,
            @Switch("silent") boolean silent,
            @Switch("force") boolean force
    ) {
        source.reply(item);
    }
}
