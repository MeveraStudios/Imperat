package studio.mevera.imperat.bukkit.test;

import org.bukkit.plugin.Plugin;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import studio.mevera.imperat.Version;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;

/**
 * The class loader of a plugin that runs on another server version than the one on the test classpath.
 *
 * <p>{@link Version} reads the server version once, when it is initialized. This loader therefore
 * defines it again, together with the classes that consult it, and hides the server classes the
 * simulated server does not ship. End a simulation with {@link MockBukkit#unmock()}.</p>
 */
final class SimulatedServer extends ClassLoader {

    private static final List<String> VERSION_DEPENDENT_CLASSES = List.of(
            "studio.mevera.imperat.Version",
            "studio.mevera.imperat.backend.capability.",
            "studio.mevera.imperat.type.TargetSelectorArgument"
    );

    private final Set<String> missingClasses;

    private SimulatedServer(Set<String> missingClasses) {
        super(SimulatedServer.class.getClassLoader());
        this.missingClasses = missingClasses;
    }

    /**
     * @param bukkitVersion  what {@code Bukkit.getBukkitVersion()} returns
     * @param missingClasses names of the server classes this server does not have
     */
    static SimulatedServer start(String bukkitVersion, Set<String> missingClasses) {
        MockBukkit.mock(new ServerMock() {
            @Override
            public String getBukkitVersion() {
                return bukkitVersion;
            }
        });
        return new SimulatedServer(missingClasses);
    }

    /** A plugin whose class was loaded by this loader. */
    Plugin plugin() {
        return (Plugin) Proxy.newProxyInstance(this, new Class<?>[]{Plugin.class}, (proxy, method, args) -> {
            throw new UnsupportedOperationException(method.getName());
        });
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (missingClasses.contains(name)) {
            throw new ClassNotFoundException(name);
        }
        if (VERSION_DEPENDENT_CLASSES.stream().noneMatch(name::startsWith)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            return loaded != null ? loaded : defineAgain(name);
        }
    }

    private Class<?> defineAgain(String name) throws ClassNotFoundException {
        try (InputStream classFile = getResourceAsStream(name.replace('.', '/') + ".class")) {
            if (classFile == null) {
                throw new ClassNotFoundException(name);
            }
            byte[] bytes = classFile.readAllBytes();
            return defineClass(name, bytes, 0, bytes.length);
        } catch (IOException e) {
            throw new ClassNotFoundException(name, e);
        }
    }
}
