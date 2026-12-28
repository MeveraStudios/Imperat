package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.List;

class ValuesSuggestionTest {

    @Test
    void suggestsEveryAliasOfAValueSeparately() {
        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Mode());

        var suggestions = imperat.autoComplete(new TestCommandSource(System.out), "mode ").join();

        assertEquals(List.of("creative", "gmc", "survival"), suggestions.stream().sorted().toList());
    }

    @RootCommand("mode")
    public static final class Mode {

        @Execute
        public void run(TestCommandSource source, @Values({"creative|gmc", "survival"}) String mode) {
        }
    }
}
