package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.concurrent.atomic.AtomicInteger;

/** A shortcut must require everything the pathway it redirects to requires. */
class ShortcutPermissionTest {

    @ParameterizedTest
    @CsvSource({
            "staff add x, '', 0",
            "staffadd x, '', 0",
            "staffadd x, root, 0",
            "staffadd x, root;group, 0",
            "staffadd x, root;group;method, 1",
            "staffadd x, group;method, 0",
            "staffadd x, root;method, 0",
    })
    void requiresEveryLevel(String line, String held, int expectedRuns) {
        var imperat = TestImperatConfig.builder().permissionChecker(TestCommandSource::hasPermission).build();
        var command = new Staff();
        imperat.registerCommand(command);
        var source = new TestCommandSource(System.out);
        for (String permission : held.split(";")) {
            source.withPerm(permission);
        }

        imperat.execute(source, line.replace("staff add", "staff group add"));

        assertEquals(expectedRuns, command.runs.get(), line + " holding " + held);
    }

    @RootCommand("staff")
    @Permission("root")
    public static final class Staff {

        final AtomicInteger runs = new AtomicInteger();

        @SubCommand("group")
        @Permission("group")
        public class Group {

            @SubCommand("add")
            @Permission("method")
            @Shortcut("staffadd")
            public void add(TestCommandSource source, String name) {
                runs.incrementAndGet();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            "paint wall color red, paint, red",
            "color red, paint, red",
            "color red, '', ",
            "paint floor colour blue, paint, blue",
            "colour blue, paint, blue",
            "paintall green, paint, green",
    })
    void aShortcutOfAPathwayCommandRunsItsMethod(String line, String held, String expected) {
        var imperat = TestImperatConfig.builder().permissionChecker(TestCommandSource::hasPermission).build();
        var command = new Paint();
        imperat.registerCommand(command);

        imperat.execute(new TestCommandSource(System.out).withPerm(held), line);

        assertEquals(expected, command.painted);
    }

    public static final class Paint {

        String painted;

        @PathwayCommand("paint wall color <color>")
        @Permission("paint")
        @Shortcut("color")
        public void wall(TestCommandSource source, String color) {
            painted = color;
        }

        @PathwayCommand({"paint floor colour <color>", "paint ground colour <color>"})
        @Permission("paint")
        @Shortcut({"colour", "paintall"})
        public void floor(TestCommandSource source, String color) {
            painted = color;
        }
    }
}
