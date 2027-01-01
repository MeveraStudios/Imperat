package studio.mevera.imperat.tests.kotlin;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.CommandParsingMode;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.command.returns.BaseReturnResolver;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.tests.commands.KotlinDefaultCommand;
import studio.mevera.imperat.tests.commands.KotlinReturnCommand;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.concurrent.TimeUnit;

public class KotlinDefaultValuesTest {

    private static ExecutionResult<TestCommandSource> executeWithCapture(
            TestImperat imperat,
            String commandLine,
            ByteArrayOutputStream out
    ) {
        TestCommandSource source = new TestCommandSource(new PrintStream(out));
        return imperat.execute(source, commandLine);
    }

    @Test
    void shouldUseKotlinDefaultWhenArgumentOmitted() {
        TestImperat imperat = TestImperatConfig.builder()
                .applyOnConfig(cfg -> cfg.setCommandParsingMode(CommandParsingMode.KOTLIN))
                .build();
        imperat.registerCommand(KotlinDefaultCommand.class);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExecutionResult<TestCommandSource> result = executeWithCapture(imperat, "kdef", out);

        assertThat(result.hasFailed()).isFalse();
        assertThat(out.toString()).contains("input=hello");
    }

    @Test
    void shouldUseProvidedValueWhenArgumentPresent() {
        TestImperat imperat = TestImperatConfig.builder()
                .applyOnConfig(cfg -> cfg.setCommandParsingMode(CommandParsingMode.KOTLIN))
                .build();
        imperat.registerCommand(KotlinDefaultCommand.class);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExecutionResult<TestCommandSource> result = executeWithCapture(imperat, "kdef hi", out);

        assertThat(result.hasFailed()).isFalse();
        assertThat(out.toString()).contains("input=hi");
    }

    @Test
    void shouldHandleReturnValuesLikeMethodCommandExecutor() {
        TestImperat imperat = TestImperatConfig.builder()
                .applyOnConfig(cfg -> {
                    cfg.setCommandParsingMode(CommandParsingMode.KOTLIN);
                })
                                      .returnResolver(String.class, new BaseReturnResolver<TestCommandSource, String>(String.class) {
                    @Override
                    public void handle(ExecutionContext<TestCommandSource> context, MethodElement method, String value) {
                        context.source().reply("returned=" + value);
                    }
                })
                .build();

        imperat.registerCommand(KotlinReturnCommand.class);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExecutionResult<TestCommandSource> result = executeWithCapture(imperat, "kret", out);

        assertThat(result.hasFailed()).isFalse();
        assertThat(out.toString()).contains("returned=ok");
    }

    @Test
    void anAsyncHandlerWithADefaultValueLeavesTheThread() throws Exception {
        TestImperat imperat = TestImperatConfig.builder()
                .applyOnConfig(cfg -> cfg.setCommandParsingMode(CommandParsingMode.KOTLIN))
                .build();
        imperat.registerCommand(KotlinDefaultCommand.class);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        var result = imperat.executeAsync(new TestCommandSource(new PrintStream(out)), "kdef async")
                             .toCompletableFuture().get(10, TimeUnit.SECONDS);

        assertThat(result.hasFailed()).isFalse();
        assertThat(out.toString()).contains("input=hello thread=").doesNotContain("thread=" + Thread.currentThread().getName());
    }

    @ParameterizedTest
    @CsvSource({
            "kdef switch, input=hello silent=false",
            "kdef switch -silent, input=hello silent=true",
            "kdef switch hi -silent, input=hi silent=true"
    })
    void aSwitchNextToADefaultValue(String line, String answer) {
        TestImperat imperat = TestImperatConfig.builder()
                .applyOnConfig(cfg -> cfg.setCommandParsingMode(CommandParsingMode.KOTLIN))
                .build();
        imperat.registerCommand(KotlinDefaultCommand.class);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        executeWithCapture(imperat, line, out);

        assertThat(out.toString()).contains(answer);
    }
}
