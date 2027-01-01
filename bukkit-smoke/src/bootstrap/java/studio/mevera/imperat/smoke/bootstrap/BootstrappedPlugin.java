package studio.mevera.imperat.smoke.bootstrap;

import org.bukkit.plugin.java.JavaPlugin;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;

/** Takes over the commands of {@link SmokeBootstrap}. The self test of the ImperatSmoke plugin runs them. */
public final class BootstrappedPlugin extends JavaPlugin {

    private final BukkitImperat<BukkitCommandSource> imperat;

    BootstrappedPlugin(BukkitImperat<BukkitCommandSource> imperat) {
        this.imperat = imperat;
    }

    @Override
    public void onEnable() {
        imperat.bindPlugin(this);
        imperat.registerCommand(new SplitCommand.InPlugin(this));
    }
}
