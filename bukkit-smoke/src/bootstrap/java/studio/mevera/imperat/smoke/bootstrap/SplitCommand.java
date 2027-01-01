package studio.mevera.imperat.smoke.bootstrap;

import org.bukkit.plugin.Plugin;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.PathwayCommand;

/** One command in two parts, because the second one needs something that only the enabled plugin has. */
final class SplitCommand {

    private SplitCommand() {
    }

    public static final class InBootstrapper {

        @PathwayCommand("smokesplit|smksplit early")
        public void early(BukkitCommandSource source) {
            source.reply("split early");
        }
    }

    public static final class InPlugin {

        private final Plugin plugin;

        InPlugin(Plugin plugin) {
            this.plugin = plugin;
        }

        @PathwayCommand("smokesplit late")
        public void late(BukkitCommandSource source) {
            source.reply("split late from " + plugin.getName());
        }
    }
}
