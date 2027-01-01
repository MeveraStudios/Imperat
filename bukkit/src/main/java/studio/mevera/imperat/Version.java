package studio.mevera.imperat;

import io.papermc.paper.ServerBuildInfo;
import org.bukkit.Bukkit;

public final class Version {

    // Since 26.1 Paper appends its build: "26.4.build.12-alpha", or "26.4.local-SNAPSHOT" when self-built.
    public static final String VERSION_EXACT = findVersion().split("-")[0].replaceAll("\\.(build\\.\\d+|local)", "");
    public static final boolean IS_FOLIA = exists("io.papermc.paper.threadedregions.RegionizedServer");
    public static final boolean IS_PAPER =
            exists("com.destroystokyo.paper.PaperConfig") || exists("io.papermc.paper.configuration.Configuration");
    public static final int MAJOR, MINOR, PATCH;
    // initialize after IS_PAPER is initialized
    //public static final String NMS = findVersion();

    static {
        try {
            final String[] versions = VERSION_EXACT.split("\\.");
            MAJOR = Integer.parseInt(versions[0]);
            MINOR = Integer.parseInt(versions[1]);
            PATCH = versions.length > 2 ? Integer.parseInt(versions[2]) : 0;
        } catch (final NumberFormatException e) {
            throw new RuntimeException("Could not parse version out of: %s".formatted(VERSION_EXACT), e);
        }
    }

    // Below the static block, because isOrOver reads the numbers that it assigns.
    public static final boolean SUPPORTS_PAPER_ASYNC_TAB_COMPLETION =
            Version.isOrOver(1, 13, 0) &&
            exists("com.destroystokyo.paper.event.server.AsyncTabCompleteEvent");

    /** A Paper bootstrapper runs before {@link Bukkit} has a server to ask. */
    private static String findVersion() {
        return Bukkit.getServer() != null ? Bukkit.getBukkitVersion() : ServerBuildInfo.buildInfo().minecraftVersionId();
    }

    /** Without initializing the class, because a bootstrapper asks long before the server uses it. */
    private static boolean exists(String className) {
        try {
            Class.forName(className, false, Version.class.getClassLoader());
            return true;
        } catch (final ClassNotFoundException e) {
            return false;
        }
    }

    public static boolean is(final int major, final int minor, final int patch) {
        return MAJOR == major && MINOR == minor && PATCH == patch;
    }

    public static boolean isOver(final int major, final int minor, final int patch) {
        if (MAJOR > major) {
            return true;
        } else if (MAJOR == major) {
            if (MINOR > minor) {
                return true;
            } else if (MINOR == minor) {
                return PATCH > patch;
            }
        }
        return false;
    }

    public static boolean isOrOver(final int major, final int minor, final int patch) {
        return is(major, minor, patch) || isOver(major, minor, patch);
    }

    public static boolean isBelow(final int major, final int minor, final int patch) {
        if (MAJOR < major) {
            return true;
        } else if (MAJOR == major) {
            if (MINOR < minor) {
                return true;
            } else if (MINOR == minor) {
                return PATCH < patch;
            }
        }
        return false;
    }

    public static boolean isOrBelow(final int major, final int minor, final int patch) {
        return is(major, minor, patch) || isBelow(major, minor, patch);
    }

}
