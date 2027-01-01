package studio.mevera.imperat.tests.responses;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.responses.Response;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.List;

/** Whether a response is sent as a reply, a warning or an error, also after its text was replaced. */
class ResponseToneTest {

    private static final class Text extends Response {

        Text(ResponseKey key, String text, String tone) {
            super(key, () -> text);
            switch (tone) {
                case "warn" -> markAsWarning();
                case "error" -> markAsError();
                default -> {
                }
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "reply, reply, reply", "reply, warn, warn", "reply, error, error",
            "warn, reply, warn", "warn, warn, warn", "warn, error, error",
            "error, reply, error", "error, error, error",
    })
    void aReplacementIsSentLikeTheOriginalUnlessItSaysOtherwise(String original, String replacement, String expected) {
        ResponseKey key = () -> "test.tone";
        var imperat = TestImperatConfig.builder().build();
        var registry = imperat.config().getResponseRegistry();
        registry.registerResponse(new Text(key, "old", original));
        registry.registerResponse(new Text(key, "new", replacement));
        List<String> messages = new ArrayList<>();
        var source = new TestCommandSource(System.out) {
            @Override
            public void reply(String message) {
                messages.add("reply " + message);
            }

            @Override
            public void warn(String message) {
                messages.add("warn " + message);
            }

            @Override
            public void error(String message) {
                messages.add("error " + message);
            }
        };
        var command = Command.create(imperat, "test").build();
        var context = imperat.config().getContextFactory().createContext(
                imperat, source, command, "test", ArgumentInput.empty());

        registry.sendResponse(key, context, null).join();

        assertThat(messages).containsExactly(expected + " new");
    }
}
