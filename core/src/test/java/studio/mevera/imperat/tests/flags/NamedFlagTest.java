package studio.mevera.imperat.tests.flags;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** {@code @Named} gives a flag one more name. Those in {@code @Flag} and {@code @Switch} are what its author expects to type. */
class NamedFlagTest {

    @ParameterizedTest
    @CsvSource({
            "pay, null false",
            "pay -a 5, 5 false",
            "pay -amt 5, 5 false",
            "pay -amount 5, 5 false",
            "pay -s, null true",
            "pay -silent -a 5, 5 true",
    })
    void everyNameWorks(String line, String expected) {
        var imperat = TestImperatConfig.builder().build();
        var command = new Pay();
        imperat.registerCommand(command);

        imperat.execute(new TestCommandSource(System.out), line);

        assertEquals(expected, command.paid);
    }

    @RootCommand("pay")
    public static final class Pay {

        String paid;

        @Execute
        public void run(
                TestCommandSource source,
                @Named("amount") @Flag({"a", "amt"}) Integer amount,
                @Named("silent") @Switch({"silent", "s"}) boolean silent
        ) {
            paid = amount + " " + silent;
        }
    }
}
