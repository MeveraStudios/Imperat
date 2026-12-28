package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** CON-01: a handler that fails still uses up the cooldown. */
class CooldownConsumptionTest {

    @Test
    void aFailedHandlerStillStartsTheCooldown() {
        var imperat = TestImperatConfig.builder().build();
        var calls = new AtomicInteger();
        imperat.registerSimpleCommand(Command.create(imperat, "boom")
                                              .pathway(CommandPathway.<TestCommandSource>builder()
                                                               .cooldown(10, TimeUnit.SECONDS)
                                                               .execute((source, context) -> {
                                                                   calls.incrementAndGet();
                                                                   throw new IllegalStateException("boom");
                                                               }))
                                              .build());
        var source = imperat.createDummySender();

        assertThat(imperat.execute(source, "boom").hasFailed()).isTrue();
        assertThat(imperat.execute(source, "boom").hasFailed()).isTrue();

        assertThat(calls).hasValue(1);
    }
}
