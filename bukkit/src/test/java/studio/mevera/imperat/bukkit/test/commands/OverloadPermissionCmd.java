package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;

@RootCommand("overload")
public class OverloadPermissionCmd {

    @Execute
    @Permission("overload.two")
    public void two(BukkitCommandSource source, @Named("x") String x, @Named("y") String y) {
        source.reply("two");
    }

    @Execute
    @Permission("overload.three")
    public void three(BukkitCommandSource source, @Named("x") String x, @Named("y") String y, @Named("z") String z) {
        source.reply("three");
    }
}
