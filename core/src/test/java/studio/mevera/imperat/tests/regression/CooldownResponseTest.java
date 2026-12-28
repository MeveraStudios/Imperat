package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** EXEC-01: a cooldown denial must reach the sender. */
class CooldownResponseTest {

    @RootCommand("delayed")
    public static class Delayed {
        @Execute
        @Cooldown(value = 60, unit = TimeUnit.SECONDS)
        public void run(TestCommandSource source) {
            source.reply("ran");
        }
    }

    private final List<String> messages = new ArrayList<>();
    private final TestCommandSource source = new TestCommandSource(System.out) {
        @Override
        public void sendMsg(String message) {
            messages.add(message);
        }
    };

    @Test
    void theSenderIsToldAboutTheCooldownExactlyOnce() {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Delayed());

        imperat.execute(source, "delayed");
        var second = imperat.execute(source, "delayed");

        assertThat(second.hasFailed()).isTrue();
        assertThat(second.getError()).isInstanceOfSatisfying(ResponseException.class,
                error -> assertThat(error.getResponseKey()).isEqualTo(ResponseKey.COOLDOWN));
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).isEqualTo("ran");
        assertThat(messages.get(1)).containsIgnoringCase("cooldown").doesNotContain("%");
    }

    @Test
    void anInvocationCancelledByAnObserverDoesNotConsumeTheCooldown() {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Delayed());
        boolean[] cancel = {true};
        imperat.listen(CommandPostProcessEvent.class, event -> event.setCancelled(cancel[0]));

        imperat.execute(source, "delayed");
        cancel[0] = false;
        var second = imperat.execute(source, "delayed");

        assertThat(second.hasFailed()).isFalse();
        assertThat(messages).containsExactly("ran");
    }
}
