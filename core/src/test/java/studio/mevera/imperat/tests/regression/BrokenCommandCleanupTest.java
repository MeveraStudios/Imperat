package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.BaseImperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.exception.InvalidCommandClassException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.io.PrintStream;
import java.util.Map;
import java.util.TreeMap;

/** A command class that fails to register leaves nothing of itself behind, and nothing else changed. */
class BrokenCommandCleanupTest {

    private static final class Platform extends BaseImperat<TestCommandSource> {

        final Map<String, String> published = new TreeMap<>();
        String rejected = "";

        Platform(ImperatConfig<TestCommandSource> config) {
            super(config);
        }

        /** A real platform converts the tree when a command is published. */
        @Override
        protected void publishToPlatform(@NotNull Command<TestCommandSource> command) {
            if (command.getName().equals(rejected)) {
                throw new IllegalStateException("The platform rejects " + rejected);
            }
            published.put(command.getName(), describe(command));
        }

        @Override
        protected void retractFromPlatform(@NotNull Command<TestCommandSource> command) {
            published.remove(command.getName());
        }

        @Override
        public TestCommandSource createDummySender() {
            return new TestCommandSource(System.out);
        }

        @Override
        public TestCommandSource wrapSender(Object sender) {
            return new TestCommandSource((PrintStream) sender);
        }

        @Override
        public Object getPlatform() {
            return null;
        }

        @Override
        public void shutdownPlatform() {
        }
    }

    private final Platform platform = new Platform(TestImperatConfig.builder().build().config());

    private static String describe(Command<TestCommandSource> command) {
        return command.getVisualizer().getVisualizationString() + command.getDedicatedPathways().size();
    }

    @BeforeEach
    void registerTheSharedRoot() {
        platform.registerCommand(new Alpha());
    }

    private Command<TestCommandSource> alpha() {
        return platform.getCommand("alpha");
    }

    @Test
    void nothingOfAPartlyParsedClassIsRegistered() {
        assertThatThrownBy(() -> platform.registerCommand(new HalfBroken()))
                .isInstanceOf(InvalidCommandClassException.class);

        assertThat(platform.getCommand("half")).isNull();
        assertThat(platform.getCommand("hf")).isNull();
        assertThat(platform.getCommand("halfgive")).isNull();
        assertThat(platform.published).containsOnlyKeys("alpha", "aone");
    }

    @Test
    void theRepairedClassCanTakeTheSameNames() {
        assertThatThrownBy(() -> platform.registerCommand(new HalfBroken()));

        platform.registerCommand(new Repaired());

        assertThat(platform.getCommand("hf")).isSameAs(platform.getCommand("half")).isNotNull();
        assertThat(platform.getCommand("halfgive")).isNotNull();
    }

    @Test
    void rootsOfABrokenClassDoNotComeBack() {
        assertThatThrownBy(() -> platform.registerCommand(new BrokenPathways()))
                .isInstanceOf(InvalidCommandClassException.class);

        platform.registerCommand(new MoreBeta());

        assertThat(platform.getCommand("gamma")).isNull();
        assertThat(platform.getSubCommand("beta", "one")).isNull();
        assertThat(platform.getSubCommand("beta", "two")).isNotNull();
    }

    @Test
    void earlierRootsOfAClassAreTakenBackWhenALaterOneIsRejected() {
        assertThatThrownBy(() -> platform.registerCommand(new SecondRootTaken()))
                .isInstanceOf(DuplicateCommandException.class);

        assertThat(platform.getCommand("free")).isNull();
        assertThat(platform.getCommand("fr")).isNull();
        assertThat(platform.getCommand("freerun")).isNull();
        assertThat(platform.published).containsOnlyKeys("alpha", "aone");
        assertThat(platform.getSubCommand("alpha", "one")).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(classes = {
            BrokenExtension.class, TakenShortcutExtension.class, AmbiguousExtension.class, TakenRootExtension.class
    })
    void aRootSharedWithABrokenClassKeepsWhatItHad(Class<?> broken) {
        platform.registerCommand(new Taken());
        var shared = alpha();
        String before = describe(shared);
        var publishedBefore = Map.copyOf(platform.published);

        assertThatThrownBy(() -> platform.registerCommand(broken));

        assertThat(alpha()).isSameAs(shared);
        assertThat(describe(shared)).isEqualTo(before);
        assertThat(platform.published).isEqualTo(publishedBefore);
        assertThat(platform.getCommand("abroken")).isNull();
        assertThat(platform.getSubCommand("alpha", "two")).isNull();
        assertThat(platform.getSubCommand("alpha", "deep")).isNull();
        var source = new TestCommandSource(System.out);
        assertThat(platform.autoComplete(source, "alpha ").join()).containsExactly("one");
        assertThat(platform.autoComplete(source, "alpha one x ").join()).isEmpty();
        assertThat(platform.execute(source, "alpha one x").hasFailed()).isFalse();
        assertThat(platform.execute(source, "aone x").hasFailed()).isFalse();
        assertThat(platform.execute(source, "alpha two x").hasFailed()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(classes = {
            BrokenExtension.class, TakenShortcutExtension.class, AmbiguousExtension.class, TakenRootExtension.class
    })
    void aRootSharedWithABrokenClassCanStillBeExtended(Class<?> broken) {
        platform.registerCommand(new Taken());
        assertThatThrownBy(() -> platform.registerCommand(broken));

        platform.registerCommand(new MoreAlpha());

        var source = new TestCommandSource(System.out);
        assertThat(platform.execute(source, "alpha one x").hasFailed()).isFalse();
        assertThat(platform.execute(source, "alpha two x").hasFailed()).isFalse();
        assertThat(platform.published).containsOnlyKeys("alpha", "aone", "taken", "tk");
    }

    /** Both names lead to one root, whichever of them the broken class uses first. */
    @ParameterizedTest
    @ValueSource(classes = {BrokenAliasFirst.class, BrokenNameFirst.class, TakenShortcutUnderAlias.class})
    void aRootExtendedUnderSeveralOfItsNamesKeepsWhatItHad(Class<?> broken) {
        platform.registerCommand(new Aliased());
        var shared = platform.getCommand("home");
        String before = describe(shared);
        var publishedBefore = Map.copyOf(platform.published);

        assertThatThrownBy(() -> platform.registerCommand(broken));

        assertThat(describe(shared)).isEqualTo(before);
        assertThat(platform.published).isEqualTo(publishedBefore);
        assertThat(shared.getSubCommand("c", false)).isNull();
        assertThat(shared.getSubCommand("d", false)).isNull();

        platform.registerCommand(new MoreAliased());

        assertThat(platform.getCommand("home")).isSameAs(shared);
        assertThat(platform.getCommand("cc")).isNull();
        assertThat(platform.published).containsOnlyKeys("alpha", "aone", "home");
        var source = new TestCommandSource(System.out);
        assertThat(platform.execute(source, "home a x").hasFailed()).isFalse();
        assertThat(platform.execute(source, "h b x").hasFailed()).isFalse();
        assertThat(platform.execute(source, "home f x").hasFailed()).isFalse();
        assertThat(platform.execute(source, "home c x").hasFailed()).isTrue();
    }

    @Test
    void aSecondRootOfOneClassTakesBackItsOtherChanges() {
        String before = describe(alpha());

        assertThatThrownBy(() -> platform.registerCommand(new SecondRootOfOneName()))
                .isInstanceOf(InvalidCommandClassException.class);

        assertThat(describe(alpha())).isEqualTo(before);
        assertThat(platform.getCommand("delta")).isNull();
        assertThat(platform.published).containsOnlyKeys("alpha", "aone");
    }

    @Test
    void aSharedRootIsPublishedAsItWasWhenThePlatformRejectsAnExtension() {
        var publishedBefore = Map.copyOf(platform.published);
        platform.rejected = "abroken";

        assertThatThrownBy(() -> platform.registerCommand(new ShortcutExtension()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The platform rejects abroken");

        assertThat(platform.published).isEqualTo(publishedBefore);
        assertThat(platform.getCommand("abroken")).isNull();
        assertThat(platform.getSubCommand("alpha", "two")).isNull();
    }

    @Test
    void reportsAnAmbiguousExtensionWithItsOwnType() {
        assertThatThrownBy(() -> platform.registerCommand(new AmbiguousExtension()))
                .isInstanceOf(AmbiguousCommandException.class);
    }

    public static class Alpha {

        @PathwayCommand("alpha one <value>")
        @Shortcut("aone")
        public void one(TestCommandSource source, String value) {
        }
    }

    public static class MoreAlpha {

        @PathwayCommand("alpha two <value>")
        public void two(TestCommandSource source, String value) {
        }
    }

    @RootCommand("taken")
    public static class Taken {

        @Execute
        @Shortcut("tk")
        public void run(TestCommandSource source) {
        }
    }

    /** Fails while it is parsed, after it added to the shared root. */
    public static class BrokenExtension {

        @ParseOrder(1)
        @PathwayCommand("alpha two <value>")
        @Shortcut("abroken")
        public void two(TestCommandSource source, String value) {
        }

        @ParseOrder(2)
        @PathwayCommand("alpha one deep <value>")
        public void deep(TestCommandSource source, String value) {
        }

        @ParseOrder(3)
        @PathwayCommand("alpha three <missing>")
        public void three(TestCommandSource source, String value) {
        }
    }

    /** Fails when the shared root is registered again. */
    public static class TakenShortcutExtension {

        @PathwayCommand("alpha two <value>")
        @Shortcut({"abroken", "tk"})
        public void two(TestCommandSource source, String value) {
        }
    }

    public static class AmbiguousExtension {

        @PathwayCommand("alpha one <other>")
        public void other(TestCommandSource source, String other) {
        }

        @PathwayCommand("alpha two <value>")
        @Shortcut("abroken")
        public void two(TestCommandSource source, String value) {
        }
    }

    /** Fails after the shared root was registered again with its new pathway. */
    public static class TakenRootExtension {

        @ParseOrder(1)
        @PathwayCommand("alpha two <value>")
        @Shortcut("abroken")
        public void two(TestCommandSource source, String value) {
        }

        @ParseOrder(2)
        @PathwayCommand("taken two <value>")
        public void taken(TestCommandSource source, String value) {
        }
    }

    public static class ShortcutExtension {

        @PathwayCommand("alpha two <value>")
        @Shortcut("abroken")
        public void two(TestCommandSource source, String value) {
        }
    }

    @RootCommand({"home", "h"})
    public static class Aliased {

        @PathwayCommand("home a <value>")
        public void a(TestCommandSource source, String value) {
        }

        @PathwayCommand("h b <value>")
        public void b(TestCommandSource source, String value) {
        }
    }

    public static class MoreAliased {

        @PathwayCommand("home f <value>")
        public void f(TestCommandSource source, String value) {
        }
    }

    public static class BrokenAliasFirst {

        @ParseOrder(1)
        @PathwayCommand("h c <value>")
        @Shortcut("cc")
        public void c(TestCommandSource source, String value) {
        }

        @ParseOrder(2)
        @PathwayCommand("home d <value>")
        public void d(TestCommandSource source, String value) {
        }

        @ParseOrder(3)
        @PathwayCommand("home e <missing>")
        public void e(TestCommandSource source, String value) {
        }
    }

    public static class BrokenNameFirst {

        @ParseOrder(1)
        @PathwayCommand("home c <value>")
        @Shortcut("cc")
        public void c(TestCommandSource source, String value) {
        }

        @ParseOrder(2)
        @PathwayCommand("h d <value>")
        public void d(TestCommandSource source, String value) {
        }

        @ParseOrder(3)
        @PathwayCommand("home e <missing>")
        public void e(TestCommandSource source, String value) {
        }
    }

    /** Fails when the root is registered again, not while the class is parsed. */
    public static class TakenShortcutUnderAlias {

        @ParseOrder(1)
        @PathwayCommand("h c <value>")
        @Shortcut({"cc", "aone"})
        public void c(TestCommandSource source, String value) {
        }

        @ParseOrder(2)
        @PathwayCommand("home d <value>")
        public void d(TestCommandSource source, String value) {
        }
    }

    public static class SecondRootOfOneName {

        @ParseOrder(1)
        @PathwayCommand("alpha two <value>")
        public void two(TestCommandSource source, String value) {
        }

        @ParseOrder(2)
        @RootCommand("delta")
        public void delta(TestCommandSource source) {
        }

        @ParseOrder(3)
        @PathwayCommand("delta set <value>")
        public void set(TestCommandSource source, String value) {
        }
    }

    @RootCommand({"half", "hf"})
    public static class HalfBroken {

        @Execute
        @Shortcut("halfgive")
        public void run(TestCommandSource source) {
        }

        @SubCommand("give")
        public void give(TestCommandSource source, Thread item) {
        }
    }

    @RootCommand({"half", "hf"})
    public static class Repaired {

        @Execute
        @Shortcut("halfgive")
        public void run(TestCommandSource source) {
        }
    }

    public static class BrokenPathways {

        @PathwayCommand("beta one <value>")
        public void one(TestCommandSource source, String value) {
        }

        @PathwayCommand("gamma one <missing>")
        public void two(TestCommandSource source, String value) {
        }
    }

    public static class MoreBeta {

        @PathwayCommand("beta two <value>")
        public void two(TestCommandSource source, String value) {
        }
    }

    public static class SecondRootTaken {

        @ParseOrder(1)
        @RootCommand({"free", "fr"})
        @Shortcut("freerun")
        public void free(TestCommandSource source) {
        }

        @ParseOrder(2)
        @RootCommand({"clash", "alpha"})
        public void clash(TestCommandSource source) {
        }
    }
}
