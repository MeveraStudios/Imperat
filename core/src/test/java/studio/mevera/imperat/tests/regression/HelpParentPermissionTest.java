package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.util.TypeWrap;

import java.util.ArrayList;
import java.util.List;

/** Help must not list a subcommand whose own class permission the reader lacks. */
class HelpParentPermissionTest {

    @ParameterizedTest
    @CsvSource({
            "'', false",
            "admin.only, true",
    })
    void listsOnlyWhatMayBeRun(String held, boolean listed) {
        var imperat = TestImperatConfig.builder()
                              .permissionChecker(TestCommandSource::hasPermission)
                              .contextArgumentProvider(
                                      TypeWrap.ofParameterized(CommandHelp.class, TestCommandSource.class).getType(),
                                      (context, parameter) -> CommandHelp.create(context)
                              )
                              .build();
        var command = new Panel();
        imperat.registerCommand(command);
        var source = new TestCommandSource(System.out);
        if (!held.isEmpty()) {
            source.withPerm(held);
        }

        imperat.execute(source, "panel");

        assertThat(command.usages.stream().anyMatch(usage -> usage.contains("admin"))).isEqualTo(listed);
    }

    @RootCommand("panel")
    public static final class Panel {

        final List<String> usages = new ArrayList<>();

        @Execute
        public void help(TestCommandSource source, CommandHelp<TestCommandSource> help) {
            help.query().forEach(entry -> usages.add(entry.getUsage()));
        }

        @SubCommand("admin")
        @Permission("admin.only")
        public class Admin {

            @SubCommand("reload")
            public void reload(TestCommandSource source) {
            }
        }
    }
}
