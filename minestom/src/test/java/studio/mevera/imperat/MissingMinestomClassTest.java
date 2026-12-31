package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.minestom.server.MinecraftServer;
import net.minestom.server.command.builder.arguments.minecraft.registry.ArgumentParticle;
import net.minestom.server.coordinate.Point;
import net.minestom.server.particle.Particle;
import net.minestom.server.utils.location.RelativeVec;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;

/** Minestom removes and moves classes between its versions. Here a class loader hides two of them. */
final class MissingMinestomClassTest {

    @Test
    void costsOnlyTheTypesThatNeedTheClass() throws Exception {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        try (var loader = new HidingClassLoader(Set.of(ArgumentParticle.class.getName(), RelativeVec.class.getName()))) {
            Thread.currentThread().setContextClassLoader(loader);
            ((Runnable) loader.loadClass(Scenario.class.getName()).getConstructor().newInstance()).run();
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    /** Runs with everything loaded by the {@link HidingClassLoader}. */
    public static final class Scenario implements Runnable {

        @Override
        public void run() {
            MinecraftServer.init();
            var imperat = MinestomImperat.builder(MinecraftServer.process()).build();

            var number = new NumberCommand();
            imperat.registerCommand(number);
            MinecraftServer.getCommandManager().executeServerCommand("number 5");
            assertThat(number.value).isEqualTo(5);

            assertThatThrownBy(() -> imperat.registerCommand(new ParticleCommand()))
                    .hasStackTraceContaining("Parameter 'effect' cannot be of type " + Particle.class.getName())
                    .hasRootCauseInstanceOf(ClassNotFoundException.class);
            assertThatThrownBy(() -> imperat.registerCommand(new PointCommand()))
                    .hasStackTraceContaining("Parameter 'position' cannot be of type " + Point.class.getName());
        }
    }

    @RootCommand("number")
    public static final class NumberCommand {

        private int value;

        @Execute
        public void run(MinestomCommandSource source, @Named("value") int value) {
            this.value = value;
        }
    }

    @RootCommand("particle")
    public static final class ParticleCommand {

        @Execute
        public void run(MinestomCommandSource source, @Named("effect") Particle effect) {
        }
    }

    @RootCommand("point")
    public static final class PointCommand {

        @Execute
        public void run(MinestomCommandSource source, @Named("position") Point position) {
        }
    }

    /** Loads the whole class path again, except for some classes. */
    private static final class HidingClassLoader extends URLClassLoader {

        private final Set<String> hidden;

        private HidingClassLoader(Set<String> hidden) {
            super(classPath(), ClassLoader.getPlatformClassLoader());
            this.hidden = hidden;
        }

        private static URL[] classPath() {
            return Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator)).map(entry -> {
                try {
                    return Path.of(entry).toUri().toURL();
                } catch (MalformedURLException ex) {
                    throw new IllegalStateException(ex);
                }
            }).toArray(URL[]::new);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (hidden.contains(name)) {
                throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
        }
    }
}
