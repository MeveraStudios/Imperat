package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;

@RootCommand("samename")
public class SameNameDifferentTypeCmd {

    @Execute
    @Permission("samename.int")
    public void number(BukkitCommandSource source, @Named("value") Integer value, @Named("unit") String unit) {
        source.reply("int");
    }

    @Execute
    @Permission("samename.bool")
    public void bool(BukkitCommandSource source, @Named("value") Boolean value, @Named("reason") String reason) {
        source.reply("bool");
    }
}
