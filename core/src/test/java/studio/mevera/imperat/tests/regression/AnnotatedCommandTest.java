package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Async;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** What a command that was read from annotations knows about where it comes from, and about the configuration. */
class AnnotatedCommandTest {

    @RootCommand("shop")
    @Description("class")
    public static class Shop {

        @Execute
        public void open(TestCommandSource source) {
        }

        @SubCommand("buy")
        @Description("method")
        public void buy(TestCommandSource source) {
        }

        @SubCommand("admin")
        @Description("inner")
        public static class Admin {

            @Execute
            public void run(TestCommandSource source) {
            }
        }

        @SubCommand("later")
        @Async
        public void later(TestCommandSource source) {
        }
    }

    public static class Methods {

        @RootCommand("ping")
        @Description("root method")
        public void ping(TestCommandSource source) {
        }

        @PathwayCommand("warp set <name>")
        @Description("pathway")
        public void warp(TestCommandSource source, String name) {
        }
    }

    @Test
    void aCommandKnowsItsAnnotations() {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommands(new Shop(), new Methods());
        var shop = imperat.getCommand("shop");

        assertThat(describedBy(shop)).isEqualTo("class");
        assertThat(describedBy(shop.getSubCommand("buy", false))).isEqualTo("method");
        assertThat(describedBy(shop.getSubCommand("admin", false))).isEqualTo("inner");
        assertThat(describedBy(imperat.getCommand("ping"))).isEqualTo("root method");
        assertThat(describedBy(imperat.getCommand("warp"))).isEqualTo("pathway");
    }

    private static String describedBy(Command<TestCommandSource> command) {
        assertThat(command.isAnnotated()).as(command.getName()).isTrue();
        return command.getAnnotatedElement().getAnnotation(Description.class).value();
    }

    @Test
    void theGlobalCoordinatorRunsWhatHasNoneOfItsOwn() {
        List<String> ran = new ArrayList<>();
        var built = new AtomicInteger();
        CommandCoordinator<TestCommandSource> global = (context, execution) -> {
            ran.add((context.getRootCommandLabelUsed() + " " + String.join(" ", context.arguments())).strip());
            execution.execute(context.source(), context);
        };
        var imperat = TestImperatConfig.builder().globalCoordinator(global).build();
        imperat.registerCommand(new Shop());
        imperat.registerSimpleCommand(Command.create(imperat, "built")
                                              .defaultExecution((source, context) -> built.incrementAndGet())
                                              .build());

        for (String line : List.of("shop", "shop buy", "shop later", "built")) {
            imperat.execute(new TestCommandSource(System.out), line);
        }

        assertThat(ran).as("all but the @Async one").containsExactly("shop", "shop buy", "built");
        assertThat(built).hasValue(1);
    }
}
