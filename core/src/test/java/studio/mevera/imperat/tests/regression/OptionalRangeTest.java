package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.Optional;

class OptionalRangeTest {

    private final Page command = new Page();
    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(command);
    }

    private void run(String line) {
        imperat.execute(new TestCommandSource(System.out), line);
    }

    @Test
    void acceptsAValueInsideTheRange() {
        run("page 3");

        assertEquals(Optional.of(3), command.received);
    }

    @Test
    void rejectsAValueOutsideTheRange() {
        run("page 30");

        assertEquals(null, command.received);
    }

    @Test
    void suggestsTheBounds() {
        var suggestions = imperat.autoComplete(new TestCommandSource(System.out), "page ").join();

        assertEquals(java.util.List.of("1", "3"), suggestions.stream().distinct().sorted().toList());
    }

    @RootCommand("page")
    public static final class Page {

        Optional<Integer> received;

        @Execute
        public void run(TestCommandSource source, @Range(min = 1, max = 5) Optional<Integer> number) {
            received = number;
        }
    }
}
