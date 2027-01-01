package studio.mevera.imperat.smoke.bootstrap;

import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Context;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;

/** Every answer says what the command got. Some of the arguments have a type that Paper cannot create in a bootstrapper. */
@RootCommand({"smokeboot", "smkboot"})
@Description("Registered by a bootstrapper")
public final class BootCommand {

    @SubCommand("ping")
    public void ping(BukkitCommandSource source, @Context Plugin plugin) {
        source.reply("boot ping from " + plugin.getName());
    }

    @SubCommand("give")
    public void give(BukkitCommandSource source, @Named("item") ItemStack item, @Named("amount") int amount) {
        source.reply("boot give item=" + item.getType() + " amount=" + amount);
    }

    @SubCommand("mode")
    public void mode(BukkitCommandSource source, @Named("mode") GameMode mode) {
        source.reply("boot mode=" + mode);
    }

    @SubCommand("world")
    public void world(BukkitCommandSource source, @Named("world") World world) {
        source.reply("boot world=" + world.getName());
    }

    @SubCommand("guarded")
    @Permission("imperatsmoke.guarded")
    public void guarded(BukkitCommandSource source, @Optional @Named("note") String note) {
        source.reply("boot guarded note=" + note);
    }
}
