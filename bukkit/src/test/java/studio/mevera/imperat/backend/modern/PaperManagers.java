package studio.mevera.imperat.backend.modern;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;

/** Gives tests the manager of any version of Paper, whichever the mock server has. */
public final class PaperManagers {

    private PaperManagers() {
    }

    /** @param equalTypes whether two string types of the same kind are equal for the server, as since Minecraft 26.4 */
    public static <S extends BukkitCommandSource> ModernPaperBrigadierManager<S> create(BukkitImperat<S> imperat, boolean equalTypes) {
        return new ModernPaperBrigadierManager<>(imperat, equalTypes);
    }
}
