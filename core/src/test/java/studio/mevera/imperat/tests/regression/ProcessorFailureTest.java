package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.events.types.CommandPreProcessEvent;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.ProcessorException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-04: a processor that throws must stop the command. */
class ProcessorFailureTest {

    private final AtomicInteger runs = new AtomicInteger();
    private final AtomicInteger responses = new AtomicInteger();

    @RootCommand("guarded")
    public class Guarded {
        @Execute
        public void run(TestCommandSource source) {
            runs.incrementAndGet();
        }
    }

    private TestImperat imperat() {
        var imperat = TestImperatConfig.builder()
                              .exceptionHandler(ProcessorException.class, (error, context) -> responses.incrementAndGet())
                              .exceptionHandler(IllegalStateException.class, (error, context) -> responses.incrementAndGet())
                              .build();
        imperat.registerCommand(new Guarded());
        return imperat;
    }

    private void assertStopped(TestImperat imperat, Class<? extends Throwable> error) {
        var result = imperat.execute(new TestCommandSource(System.out), "guarded");

        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).isInstanceOf(error);
        assertThat(runs).hasValue(0);
        assertThat(responses).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aCheckedFailureStopsTheHandler(boolean pre) {
        var imperat = imperat();
        var command = imperat.getCommand("guarded");
        if (pre) {
            command.addPreProcessor(context -> {
                throw new CommandException("stop");
            });
        } else {
            command.addPostProcessor(context -> {
                throw new CommandException("stop");
            });
        }

        assertStopped(imperat, ProcessorException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anUncheckedFailureStopsTheHandler(boolean pre) {
        var imperat = imperat();
        var command = imperat.getCommand("guarded");
        if (pre) {
            command.addPreProcessor(context -> {
                throw new IllegalStateException("stop");
            });
        } else {
            command.addPostProcessor(context -> {
                throw new IllegalStateException("stop");
            });
        }

        assertStopped(imperat, IllegalStateException.class);
    }

    @Test
    void aThrowingObserverDoesNotStopTheHandler() {
        var imperat = imperat();
        imperat.listen(CommandPreProcessEvent.class, event -> {
            throw new IllegalStateException("observer");
        });
        imperat.listen(CommandPostProcessEvent.class, event -> {
            throw new IllegalStateException("observer");
        });

        var result = imperat.execute(new TestCommandSource(System.out), "guarded");

        assertThat(result.hasFailed()).isFalse();
        assertThat(runs).hasValue(1);
    }
}
