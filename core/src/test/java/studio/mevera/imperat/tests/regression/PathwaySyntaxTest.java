package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.concurrent.atomic.AtomicInteger;

class PathwaySyntaxTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "ping",
            "pong",
            "home set-default base",
            "home sd base",
            "my-warp",
            "mw",
    })
    void registersTheSyntax(String line) {
        var imperat = TestImperatConfig.builder().build();
        var command = new Commands();
        imperat.registerCommand(command);

        imperat.execute(new TestCommandSource(System.out), line);

        assertEquals(1, command.runs.get(), line);
    }

    public static final class Commands {

        final AtomicInteger runs = new AtomicInteger();

        @PathwayCommand("ping|pong")
        public void ping(TestCommandSource source) {
            runs.incrementAndGet();
        }

        @PathwayCommand("home  set-default|sd <name>")
        public void setDefault(TestCommandSource source, String name) {
            runs.incrementAndGet();
        }

        @PathwayCommand("my-warp|mw")
        public void warp(TestCommandSource source) {
            runs.incrementAndGet();
        }
    }
}
