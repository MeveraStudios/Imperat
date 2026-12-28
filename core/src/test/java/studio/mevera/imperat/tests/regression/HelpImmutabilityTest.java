package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.tree.help.HelpQuery;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-03: reading help must not change the registered command. */
class HelpImmutabilityTest {

    @RootCommand("sample")
    public static class Sample {
        @Execute
        @Permission("use")
        public void run(TestCommandSource source, @Permission("read") String x) {
        }
    }

    @Test
    void repeatedQueriesLeaveThePermissionsUnchanged() {
        var imperat = TestImperatConfig.builder().permissionChecker(TestCommandSource::hasPermission).build();
        imperat.registerCommand(new Sample());
        var command = imperat.getCommand("sample");
        CommandPathway<TestCommandSource> pathway = command.getDedicatedPathways().stream()
                                                            .filter(p -> p.size() > 0)
                                                            .findFirst()
                                                            .orElseThrow();
        List<String> permissions = List.copyOf(pathway.getPermissionsData().getPermissions());
        String condition = pathway.getPermissionsData().getCondition().toString();

        var first = command.tree().queryHelp(HelpQuery.<TestCommandSource>builder().build());
        for (int i = 0; i < 10_000; i++) {
            command.tree().queryHelp(HelpQuery.<TestCommandSource>builder().build());
        }
        var last = command.tree().queryHelp(HelpQuery.<TestCommandSource>builder().build());

        assertThat(pathway.getPermissionsData().getPermissions()).containsExactlyElementsOf(permissions);
        assertThat(pathway.getPermissionsData().getCondition()).hasToString(condition);
        for (var result : List.of(first, last)) {
            assertThat(result).isNotEmpty().allSatisfy(entry -> {
                assertThat(entry.getPathway().getPermissionsData()).isNotSameAs(pathway.getPermissionsData());
                if (entry.getPathway().size() > 0) {
                    assertThat(entry.getPathway().getPermissionsData().getCondition()).hasToString(condition);
                }
            });
        }
    }
}
