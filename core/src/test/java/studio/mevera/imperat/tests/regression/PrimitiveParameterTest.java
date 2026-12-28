package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

class PrimitiveParameterTest {

    private final Numbers command = new Numbers();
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
    void fillsPrimitiveArrays() {
        run("numbers ints 1 2 3");
        assertArrayEquals(new int[]{1, 2, 3}, (int[]) command.received);

        run("numbers doubles 1.5 2");
        assertArrayEquals(new double[]{1.5, 2}, (double[]) command.received);
    }

    @Test
    void treatsPrimitiveArraysAsGreedy() {
        var ints = imperat.getCommand("numbers").getSubCommand("ints", false);

        var values = ints.getDedicatedPathways().stream()
                             .filter(pathway -> pathway.size() > 0)
                             .findFirst()
                             .orElseThrow()
                             .getArgumentAt(0);

        assertTrue(values.isGreedy());
    }

    @Test
    void passesZeroForOmittedPrimitives() {
        run("numbers omitted");

        assertEquals("0 0 false", command.received);
    }

    @RootCommand("numbers")
    public static final class Numbers {

        Object received;

        @Execute
        public void root(TestCommandSource source) {
        }

        @SubCommand("ints")
        public void ints(TestCommandSource source, int[] values) {
            received = values;
        }

        @SubCommand("doubles")
        public void doubles(TestCommandSource source, double[] values) {
            received = values;
        }

        @SubCommand("omitted")
        public void omitted(TestCommandSource source, @Optional int count, @Flag("size") int size, @Optional boolean force) {
            received = count + " " + size + " " + force;
        }
    }
}
