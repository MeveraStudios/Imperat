package studio.mevera.imperat.smoke.bootstrap;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.bootstrap.PluginProviderContext;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.ImperatBootstrap;

/** Registers {@link BootCommand} and a part of {@link SplitCommand} as early as Paper allows it. */
@SuppressWarnings("UnstableApiUsage")
public final class SmokeBootstrap implements PluginBootstrap {

    private BukkitImperat<BukkitCommandSource> imperat;

    @Override
    public void bootstrap(@NotNull BootstrapContext context) {
        imperat = ImperatBootstrap.builder(context).build();
        imperat.registerCommand(new BootCommand());
        imperat.registerCommand(new SplitCommand.InBootstrapper());
    }

    @Override
    public @NotNull JavaPlugin createPlugin(@NotNull PluginProviderContext context) {
        return new BootstrappedPlugin(imperat);
    }
}
