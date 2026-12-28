package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

/** A value outside its {@code @Range} has to be answered with a message. */
class RangeMessageTest {

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    private String runOutOfRange(TestImperat imperat) {
        imperat.registerCommand(new RangedCommand());
        imperat.execute(new TestCommandSource(new PrintStream(output)), "ranged 50");
        return output.toString().strip();
    }

    @Test
    void sendsTheDefaultMessage() {
        var reply = runOutOfRange(TestImperatConfig.builder().build());

        assertEquals("Value '50' entered for argument '<amount>' must be within 1.0-10.0", reply);
    }

    @Test
    void sendsAReplacementThatDeclaresOnlyWhatItUses() {
        var imperat = TestImperatConfig.builder().build();
        imperat.config().getResponseRegistry()
                .registerResponse(ResponseKey.NUMBER_OUT_OF_RANGE, () -> "%value% is not %range%", "value", "range");

        assertEquals("50 is not within 1.0-10.0", runOutOfRange(imperat));
    }

    @RootCommand("ranged")
    public static final class RangedCommand {

        @Execute
        public void run(TestCommandSource source, @Named("amount") @Range(min = 1, max = 10) int amount) {
        }
    }
}
