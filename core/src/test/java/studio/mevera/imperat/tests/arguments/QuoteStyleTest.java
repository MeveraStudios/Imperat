package studio.mevera.imperat.tests.arguments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static studio.mevera.imperat.context.QuoteStyle.DOUBLE;
import static studio.mevera.imperat.context.QuoteStyle.NONE;
import static studio.mevera.imperat.context.QuoteStyle.SINGLE;
import static studio.mevera.imperat.context.QuoteStyle.UNKNOWN;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.context.ArgumentInput;

class QuoteStyleTest {

    @Test
    void rememberHowEachTokenWasQuoted() {
        ArgumentInput input = ArgumentInput.parse("a 'b c' \"d\" \"e");

        assertEquals(NONE, input.quoteStyleAt(0));
        assertEquals(SINGLE, input.quoteStyleAt(1));
        assertEquals(DOUBLE, input.quoteStyleAt(2));
        assertEquals(NONE, input.quoteStyleAt(3));
    }

    @Test
    void changedInputDoesNotClaimToKnow() {
        ArgumentInput input = ArgumentInput.parse("a 'b c'");
        input.set(0, "changed");

        assertEquals(UNKNOWN, input.quoteStyleAt(1));
    }
}
