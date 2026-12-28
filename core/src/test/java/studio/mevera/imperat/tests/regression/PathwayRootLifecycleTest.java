package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** A {@code @PathwayCommand} root lives exactly as long as its registration. */
class PathwayRootLifecycleTest {

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder().build();
    }

    @Test
    void anUnregisteredRootStaysUnregistered() {
        imperat.registerCommand(new Alpha());
        imperat.unregisterCommand("alpha");

        imperat.registerCommand(new Beta());

        assertNull(imperat.getCommand("alpha"));
        assertNotNull(imperat.getCommand("beta"));
    }

    @Test
    void aRejectedRootDoesNotFailLaterRegistrations() {
        imperat.registerCommand(Command.create(imperat, "alpha").build());
        assertThrows(RuntimeException.class, () -> imperat.registerCommand(new Alpha()));

        assertDoesNotThrow(() -> imperat.registerCommand(new Beta()));
    }

    @Test
    void classesCanShareARoot() {
        imperat.registerCommand(new Alpha());
        imperat.registerCommand(new MoreAlpha());

        var source = new TestCommandSource(System.out);
        assertNotNull(imperat.execute(source, "alpha one x").getExecutionContext());
        assertNotNull(imperat.execute(source, "alpha two x").getExecutionContext());
    }

    public static final class Alpha {

        @PathwayCommand("alpha one <value>")
        public void one(TestCommandSource source, String value) {
        }
    }

    public static final class MoreAlpha {

        @PathwayCommand("alpha two <value>")
        public void two(TestCommandSource source, String value) {
        }
    }

    public static final class Beta {

        @PathwayCommand("beta one <value>")
        public void one(TestCommandSource source, String value) {
        }
    }
}
