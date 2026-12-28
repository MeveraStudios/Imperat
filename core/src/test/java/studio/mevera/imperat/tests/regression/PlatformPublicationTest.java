package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.BaseImperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.io.PrintStream;
import java.util.Set;
import java.util.TreeSet;

/** What a platform knows has to follow what is registered, shortcuts included. */
class PlatformPublicationTest {

    private static final class Platform extends BaseImperat<TestCommandSource> {

        final Set<String> published = new TreeSet<>();

        Platform(ImperatConfig<TestCommandSource> config) {
            super(config);
        }

        @Override
        protected void publishToPlatform(@NotNull Command<TestCommandSource> command) {
            published.add(command.getName());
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

    @Test
    void publishesShortcuts() {
        platform.registerCommand(new Party());

        assertThat(platform.published).containsExactly("party", "pinvite");
    }

    @ParameterizedTest
    @ValueSource(strings = {"party", "pt", "pinvite"})
    void unregisteringAnyLabelRetractsEverythingPublished(String label) {
        platform.registerCommand(new Party());

        platform.unregisterCommand(label);

        assertThat(platform.published).isEmpty();
        assertThat(platform.getRegisteredCommands()).isEmpty();
    }

    @Test
    void unregisteringAllRetractsEverythingPublished() {
        platform.registerCommand(new Party());

        platform.unregisterAllCommands();

        assertThat(platform.published).isEmpty();
    }

    @RootCommand({"party", "pt"})
    public static final class Party {

        @SubCommand("invite")
        @Shortcut("pinvite")
        public void invite(TestCommandSource source, String receiver) {
        }
    }
}
