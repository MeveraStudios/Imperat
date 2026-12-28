package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.BaseImperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.events.types.CommandPostRegistrationEvent;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** REG-01: a platform is told about a command only once the core has accepted it. */
class RegistrationOrderTest {

    private static final class Platform extends BaseImperat<TestCommandSource> {

        final List<Command<TestCommandSource>> published = new ArrayList<>();
        final List<Command<TestCommandSource>> retracted = new ArrayList<>();
        final List<Throwable> postErrors = new ArrayList<>();
        RuntimeException failure;

        @SuppressWarnings("unchecked")
        Platform(ImperatConfig<TestCommandSource> config) {
            super(config);
            listen(CommandPostRegistrationEvent.class, event -> postErrors.add(event.getFailureCause()));
        }

        @Override
        protected void publishToPlatform(@NotNull Command<TestCommandSource> command) {
            assertThat(getCommand(command.getName())).isSameAs(command);
            if (failure != null) {
                throw failure;
            }
            published.add(command);
        }

        @Override
        protected void retractFromPlatform(@NotNull Command<TestCommandSource> command) {
            retracted.add(command);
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

    private Command<TestCommandSource> command(String name) {
        return Command.create(platform, name)
                       .pathway(CommandPathway.<TestCommandSource>builder().execute((source, context) -> {
                       }))
                       .build();
    }

    @Test
    void publishesAfterTheCoreAcceptsTheCommand() {
        var command = command("greet");

        platform.registerSimpleCommand(command);

        assertThat(platform.published).containsExactly(command);
        assertThat(platform.postErrors).containsExactly((Throwable) null);
    }

    @Test
    void aRejectedCommandIsNeverPublished() {
        platform.registerSimpleCommand(command("greet"));
        platform.published.clear();

        assertThatThrownBy(() -> platform.registerSimpleCommand(command("greet")))
                .isInstanceOf(DuplicateCommandException.class);
        assertThat(platform.published).isEmpty();
    }

    @Test
    void aPublicationFailureRollsTheCoreBack() {
        var command = command("greet");
        platform.failure = new IllegalStateException("native registration refused");

        assertThatThrownBy(() -> platform.registerSimpleCommand(command)).isSameAs(platform.failure);

        assertThat(platform.getCommand("greet")).isNull();
        assertThat(platform.retracted).containsExactly(command);
        assertThat(platform.postErrors).containsExactly(platform.failure);
    }

    @Test
    void aFailedRefreshKeepsTheEarlierRegistration() {
        var command = command("greet");
        platform.registerSimpleCommand(command);
        platform.failure = new IllegalStateException("native refresh refused");

        assertThatThrownBy(() -> platform.registerSimpleCommand(command)).isSameAs(platform.failure);

        assertThat(platform.getCommand("greet")).isSameAs(command);
        assertThat(platform.retracted).isEmpty();
    }
}
