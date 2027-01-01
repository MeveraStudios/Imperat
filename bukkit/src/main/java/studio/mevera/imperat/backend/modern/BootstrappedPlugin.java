package studio.mevera.imperat.backend.modern;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.papermc.paper.plugin.configuration.PluginMeta;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;

import java.util.logging.Logger;

/**
 * A plugin whose bootstrapper registers commands. The plugin itself only comes later, and its commands cannot run until
 * it is enabled.
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class BootstrappedPlugin {

    private final PluginMeta meta;
    private final Logger logger;
    private volatile @Nullable Plugin plugin;

    public BootstrappedPlugin(@NotNull PluginMeta meta) {
        this.meta = meta;
        // Paper has created the logger of the plugin by now, and gives it this name.
        String prefix = meta.getLoggerPrefix();
        this.logger = Logger.getLogger(prefix != null ? prefix : meta.getName());
    }

    public @NotNull PluginMeta meta() {
        return meta;
    }

    public @NotNull Logger logger() {
        return logger;
    }

    /** @throws IllegalArgumentException if {@code plugin} is another one */
    public void requireSame(@NotNull Plugin plugin) {
        if (!plugin.getName().equals(meta.getName())) {
            throw new IllegalArgumentException("The commands belong to the plugin '" + meta.getName() + "', whose bootstrapper registered them, "
                                                       + "and not to '" + plugin.getName() + "'.");
        }
    }

    public void bind(@NotNull Plugin plugin) {
        this.plugin = plugin;
    }

    void requireEnabled(@NotNull Command<?> command) throws CommandSyntaxException {
        Plugin bound = plugin;
        if (bound != null && bound.isEnabled()) {
            return;
        }
        if (bound == null && Bukkit.getPluginManager().isPluginEnabled(meta.getName())) {
            logger.warning("The command '/" + command.getName() + "' cannot run, because the plugin has not taken over the commands "
                                   + "of its bootstrapper. Call bindPlugin(this) on the BukkitImperat in onEnable().");
        }
        throw new SimpleCommandExceptionType(new LiteralMessage(
                "The command '/" + command.getName() + "' is not available, because the plugin '" + meta.getName() + "' is not enabled.")).create();
    }
}
