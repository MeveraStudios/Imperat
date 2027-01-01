package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** A word that is the name of a subcommand runs it, also where an optional argument could take the word. */
class SubcommandBesideOptionalTest {

    private static String ran;

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        ran = null;
        imperat = TestImperatConfig.builder().build();
        imperat.registerCommands(new Region(), new Home());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            region set                   | set null
            region set 5                 | set 5
            region set big               | set big
            region set color red         | color red
            region set color red -in x   | color red x
            region speed                 | speed null
            region speed 5               | speed 5
            region speed limit 7         | limit 7
            region speed limit           | limit 1
            region speed limit x         |
            region say                   | say null
            region say hello you         | say hello you
            region say clear             | clear
            region say clear the sky     | say clear the sky
            region say hello -loud you   | say hello you loudly
            region say hello -loud       | say hello loudly
            region say -loud hello       | say hello loudly
            home                         | home null
            home base                    | home base
            home set base                | home set base
            """)
    void runs(String line, String expected) {
        imperat.execute(new TestCommandSource(System.out), line);

        assertThat(ran).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            'region set '              | big,color
            'region set color '        | red,-in
            'region set color red '    | -in
            'region set color -in '    | wall
            'region set big '          |
            'region speed '            | 1,limit
            'region speed limit '      | 10
            'home '                    | base,set
            'home set '                | new
            """)
    void suggests(String line, String expected) {
        assertThat(imperat.autoComplete(new TestCommandSource(System.out), line).join())
                .containsExactlyInAnyOrder(expected == null ? new String[0] : expected.split(","));
    }

    @RootCommand("home")
    public static class Home {

        @Execute
        public void home(TestCommandSource source, @Optional @Suggest("base") String name) {
            ran = "home " + name;
        }

        @SubCommand("set")
        public void set(TestCommandSource source, @Suggest("new") String name) {
            ran = "home set " + name;
        }
    }

    @RootCommand("region")
    public static class Region {

        @SubCommand("set")
        public static class Set {

            @Execute
            public void set(TestCommandSource source, @Optional @Suggest("big") String value) {
                ran = "set " + value;
            }

            @SubCommand("color")
            public void color(TestCommandSource source, @Suggest("red") String color, @Flag("in") @Suggest("wall") String in) {
                ran = "color " + color + (in == null ? "" : " " + in);
            }
        }

        @SubCommand("speed")
        public static class Speed {

            @Execute
            public void speed(TestCommandSource source, @Optional @Suggest("1") Integer value) {
                ran = "speed " + value;
            }

            @SubCommand("limit")
            public void limit(TestCommandSource source, @Default("1") @Suggest("10") int value) {
                ran = "limit " + value;
            }
        }

        @SubCommand("say")
        public static class Say {

            @Execute
            public void say(TestCommandSource source, @Optional @Greedy @Suggest("hi") String text, @Switch("loud") boolean loud) {
                ran = "say " + text + (loud ? " loudly" : "");
            }

            @SubCommand("clear")
            public void clear(TestCommandSource source) {
                ran = "clear";
            }
        }
    }
}
