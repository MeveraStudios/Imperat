package studio.mevera.imperat;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.backend.capability.impl.ModernPaperRegistration;
import studio.mevera.imperat.providers.CommandSourceMapper;

/**
 * Registers commands from the bootstrapper of a Paper plugin, which has a {@code paper-plugin.yml}. Such commands exist
 * before the server and the plugin do, so the functions of data packs can use them.
 *
 * <pre>{@code
 * public final class MyBootstrap implements PluginBootstrap {
 *     private BukkitImperat<BukkitCommandSource> imperat;
 *
 *     @Override
 *     public void bootstrap(BootstrapContext context) {
 *         imperat = ImperatBootstrap.builder(context).build();
 *         imperat.registerCommand(WarpCommand.class);
 *     }
 *
 *     @Override
 *     public JavaPlugin createPlugin(PluginProviderContext context) {
 *         return new MyPlugin(imperat);
 *     }
 * }
 *
 * public final class MyPlugin extends JavaPlugin {
 *     private final BukkitImperat<BukkitCommandSource> imperat;
 *
 *     MyPlugin(BukkitImperat<BukkitCommandSource> imperat) {
 *         this.imperat = imperat;
 *     }
 *
 *     @Override
 *     public void onEnable() {
 *         imperat.bindPlugin(this);
 *     }
 * }
 * }</pre>
 *
 * <h2>Until the plugin is bound</h2>
 * The commands are known to the server, but running one fails with a message that says so. The methods of a command only
 * run after {@link BukkitImperat#bindPlugin}, so they can use the server and take the {@code Plugin} as a parameter. The
 * constructors and dependencies of a command class cannot: they are resolved when the command is registered.
 *
 * <h2>More commands in the plugin</h2>
 * {@code onEnable()} can register more commands, and extend those of the bootstrapper, for example with another class that
 * uses the same {@code @PathwayCommand} root. After changing a {@code Command} by hand, call
 * {@link BukkitImperat#updateCommand}: commands that are not registered again stay as they were. Functions are read before
 * that, so one that needs such an addition only loads with the next {@code /minecraft:reload}.
 *
 * <h2>Limits of a bootstrapper</h2>
 * <ul>
 *   <li>Neither {@code Bukkit} nor the registries of the server can be used in {@code bootstrap(BootstrapContext)}. That
 *       includes the factories of argument types that need registries, such as {@code PaperArgumentTypes.itemStack()}.
 *       Imperat's own types for these values work, because they wait for the server, and so do the factories for
 *       {@link BukkitConfigBuilder#brigadierType}. A Brigadier type that cannot be used is therefore logged later on,
 *       instead of failing {@code registerCommand}.</li>
 *   <li>There are no worlds when the server reads the data packs for the first time, so a function whose command has a
 *       {@code World} argument only loads with the next {@code /minecraft:reload}. The same holds for any Paper plugin.</li>
 *   <li>Paper refuses {@code /reload} on a server with such commands. {@code /minecraft:reload} works, and keeps them.</li>
 * </ul>
 *
 * @since 4.5.0
 */
public final class ImperatBootstrap {

    private ImperatBootstrap() {
    }

    /**
     * Like {@link BukkitImperat#builder(org.bukkit.plugin.Plugin)}, for the time before there is a plugin. {@code build()}
     * throws an {@link IllegalStateException} when {@code bootstrap(BootstrapContext)} has returned.
     */
    public static @NotNull BukkitConfigBuilder<BukkitCommandSource> builder(@NotNull BootstrapContext context) {
        return builder(context, BukkitCommandSource.class, CommandSourceMapper.identity());
    }

    /** {@link #builder(BootstrapContext)} with a source type of your own. */
    public static <S extends BukkitCommandSource> @NotNull BukkitConfigBuilder<S> builder(
            @NotNull BootstrapContext context, @NotNull Class<S> sourceClass, @NotNull CommandSourceMapper<BukkitCommandSource, S> mapper
    ) {
        return new Builder<>(context, sourceClass, mapper);
    }

    private static final class Builder<S extends BukkitCommandSource> extends BukkitConfigBuilder<S> {

        private final BootstrapContext context;

        private Builder(BootstrapContext context, Class<S> sourceClass, CommandSourceMapper<BukkitCommandSource, S> mapper) {
            super(null, sourceClass, mapper);
            this.context = context;
        }

        @Override
        public @NotNull BukkitImperat<S> build() {
            AdventureProvider<CommandSender> adventureProvider = completeConfig();
            ModernPaperRegistration<S> backend = new ModernPaperRegistration<>();
            BukkitImperat<S> imperat = new BukkitImperat<>(adventureProvider, config, brigadierTypes(), overridesBrigadierMessaging(), backend);
            backend.initialize(context, imperat, adventureProvider);
            backend.applyArgumentTypeDefaults(config);
            return imperat;
        }
    }
}
