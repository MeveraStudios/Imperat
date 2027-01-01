package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.base.AnnotationFactory;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;

/** A command class may contain any other class. Only those with a part of a command have to be created by Imperat. */
class HelperClassInCommandTest {

    private final TestCommandSource source = new TestCommandSource(System.out);

    @ParameterizedTest
    @ValueSource(strings = {"arena", "arena join", "arena group leave"})
    void helperClassesAreNoPartOfTheCommand(String line) {
        var imperat = TestImperatConfig.builder().build();
        var arena = new Arena(new ArrayList<>());
        imperat.registerCommand(arena);

        imperat.execute(source, line);

        assertEquals(List.of(line), arena.log);
    }

    @Test
    void aHelperClassIsNotCreated() {
        WithCounted.Counted.created = 0;
        TestImperatConfig.builder().build().registerCommand(new WithCounted());

        assertEquals(0, WithCounted.Counted.created);
    }

    @Test
    void anAnnotationOfThePluginMayMakeANestedClassASubcommand() {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerAnnotationReplacer(Part.class, (element, part) -> List.of(AnnotationFactory.create(SubCommand.class, "value", new String[]{part.value()})));
        var command = new WithPart();
        imperat.registerCommand(command);

        imperat.execute(source, "whole part");

        assertEquals(List.of("part"), command.log);
    }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Part {

        String value();
    }

    @RootCommand("whole")
    public static final class WithPart {

        final List<String> log = new ArrayList<>();

        @Part("part")
        public class Inner {

            @Execute
            public void run(TestCommandSource source) {
                log.add("part");
            }
        }
    }

    @RootCommand("counted")
    public static final class WithCounted {

        @Execute
        public void run(TestCommandSource source) {
        }

        public static final class Counted {

            static int created;

            public Counted() {
                created++;
            }
        }
    }

    @RootCommand("arena")
    public static final class Arena {

        final List<String> log;

        Arena(List<String> log) {
            this.log = log;
        }

        /** What a plugin often does with a {@code BukkitRunnable}. */
        @Execute
        public void main(TestCommandSource source) {
            Runnable anonymous = new Runnable() {
                @Override
                public void run() {
                    log.add("arena");
                }
            };
            class Local implements Runnable {

                private final Runnable next;

                Local(Runnable next) {
                    this.next = next;
                }

                @Override
                public void run() {
                    next.run();
                }
            }

            new Local(anonymous).run();
        }

        @SubCommand("join")
        public void join(TestCommandSource source) {
            log.add(new Entry("arena join", 1).line());
        }

        private record Entry(String line, int amount) {
        }

        private static final class Secret {

            private Secret(String needed) {
            }
        }

        @SubCommand("group")
        public class Group {

            @SubCommand("leave")
            public void leave(TestCommandSource source) {
                log.add(new Entry("arena group leave", 1).line());
            }
        }
    }
}
