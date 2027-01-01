package studio.mevera.imperat.backend.modern;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;

/**
 * The sender with which Paper reads the functions of data packs, before it is known who will run them. It has every
 * permission, and a function with a command that it cannot use does not load.
 */
final class DataPackSender {

    /** Not part of the API. */
    private static final String CLASS_NAME = "io.papermc.paper.brigadier.NullCommandSender";

    private DataPackSender() {
    }

    static boolean isBehind(@NotNull BukkitCommandSource source) {
        return source.origin().getClass().getName().equals(CLASS_NAME);
    }
}
