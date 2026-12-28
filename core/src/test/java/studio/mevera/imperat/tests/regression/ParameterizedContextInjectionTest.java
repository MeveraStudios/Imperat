package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Context;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.util.TypeWrap;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Platform builders register generic context types through {@link TypeWrap#ofParameterized}. */
class ParameterizedContextInjectionTest {

    @Test
    void builtTypesEqualTheReflectedOnes() {
        assertSameKey(
                new TypeWrap<CommandHelp<TestCommandSource>>() {
                }.getType(),
                TypeWrap.ofParameterized(CommandHelp.class, TestCommandSource.class).getType()
        );
        assertSameKey(
                new TypeWrap<Map.Entry<String, Integer>>() {
                }.getType(),
                TypeWrap.ofParameterized(Map.Entry.class, String.class, Integer.class).getType()
        );
    }

    @Test
    void injectsATypeRegisteredThroughOfParameterized() {
        TestImperat imperat = TestImperatConfig.builder()
                                      .contextArgumentProvider(
                                              TypeWrap.ofParameterized(ExecutionContext.class, TestCommandSource.class).getType(),
                                              (context, parameter) -> context
                                      )
                                      .build();
        var command = new ContextCommand();
        imperat.registerCommand(command);

        imperat.execute(new TestCommandSource(System.out), "parameterizedcontext");

        assertNotNull(command.injected.get());
    }

    private static void assertSameKey(Object reflected, Object built) {
        assertEquals(reflected, built);
        assertEquals(built, reflected);
        assertEquals(reflected.hashCode(), built.hashCode());
    }

    @RootCommand("parameterizedcontext")
    public static final class ContextCommand {

        final AtomicReference<Object> injected = new AtomicReference<>();

        @Execute
        public void run(TestCommandSource source, @Context ExecutionContext<TestCommandSource> context) {
            injected.set(context);
        }
    }
}
