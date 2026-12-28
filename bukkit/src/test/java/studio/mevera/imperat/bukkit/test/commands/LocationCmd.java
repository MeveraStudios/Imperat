package studio.mevera.imperat.bukkit.test.commands;

import org.bukkit.Location;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;

@RootCommand("whereto")
public final class LocationCmd {

    @Execute
    public void run(BukkitCommandSource source, @Named("where") Location where) {
    }
}
