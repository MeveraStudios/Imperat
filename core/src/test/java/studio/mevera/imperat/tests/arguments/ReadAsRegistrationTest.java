package studio.mevera.imperat.tests.arguments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static studio.mevera.imperat.command.arguments.StringMode.ANY_QUOTED;
import static studio.mevera.imperat.command.arguments.StringMode.DOUBLE_QUOTED_ONLY;
import static studio.mevera.imperat.command.arguments.StringMode.GREEDY;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.ReadAs;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

class ReadAsRegistrationTest {

    private final TestImperat imperat = TestImperatConfig.builder().build();

    private void assertRejected(Object command) {
        Throwable error = assertThrows(RuntimeException.class, () -> imperat.registerCommand(command));
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        assertTrue(messages.toString().contains("@ReadAs"), messages.toString());
    }

    @Test
    void greedyModeMakesAGreedyArgument() {
        Argument<TestCommandSource> argument = Argument.<TestCommandSource>requiredText("reason").stringMode(GREEDY).build();

        assertTrue(argument.isGreedy());
        assertTrue(argument.isGreedyString());
        assertEquals(-1, argument.greedyLimit());
        assertEquals(GREEDY, argument.stringMode());
    }

    @Test
    void builderRejectsAModeThatContradictsGreedy() {
        var builder = Argument.<TestCommandSource>requiredGreedy("reason").stringMode(ANY_QUOTED);

        assertThrows(IllegalStateException.class, builder::build);
    }

    @Test
    void onANumber() {
        assertRejected(new OnANumber());
    }

    @Test
    void onASwitch() {
        assertRejected(new OnASwitch());
    }

    @Test
    void greedyAnnotationWithAQuotedMode() {
        assertRejected(new GreedyAndQuoted());
    }

    @Test
    void greedyModeOnAFlag() {
        assertRejected(new GreedyFlag());
    }

    @RootCommand("a")
    public static class OnANumber {

        @Execute
        public void run(TestCommandSource source, @ReadAs(DOUBLE_QUOTED_ONLY) int amount) {
        }
    }

    @RootCommand("b")
    public static class OnASwitch {

        @Execute
        public void run(TestCommandSource source, @Switch("s") @ReadAs(DOUBLE_QUOTED_ONLY) boolean silent) {
        }
    }

    @RootCommand("c")
    public static class GreedyAndQuoted {

        @Execute
        public void run(TestCommandSource source, @Greedy @ReadAs(DOUBLE_QUOTED_ONLY) String reason) {
        }
    }

    @RootCommand("d")
    public static class GreedyFlag {

        @Execute
        public void run(TestCommandSource source, @Flag("r") @ReadAs(GREEDY) String reason) {
        }
    }
}
