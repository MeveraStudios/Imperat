package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-10: recursive sub-command lookup must visit every sibling branch. */
class NestedCommandLookupTest {

    @RootCommand("root")
    public static class Root {
        @SubCommand("admin")
        public static class Admin {
            @SubCommand("users")
            public static class Users {
                @SubCommand("list")
                public static class Listing {
                    @Execute
                    public void run(TestCommandSource source) {
                    }
                }
            }

            @SubCommand("permissions")
            public static class Permissions {
                @SubCommand({"grant", "g"})
                public static class Grant {
                    @Execute
                    public void run(TestCommandSource source) {
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "users", "list", "permissions", "grant", "g"})
    void findsCommandsInEveryBranch(String name) {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Root());

        var found = imperat.getSubCommand("root", name);

        assertThat(found).isNotNull();
        assertThat(found.hasName(name)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "root"})
    void returnsNullForAnAbsentName(String name) {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Root());

        assertThat(imperat.getSubCommand("root", name)).isNull();
    }
}
