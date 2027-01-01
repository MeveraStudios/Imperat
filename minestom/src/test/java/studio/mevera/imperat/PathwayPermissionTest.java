package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import net.minestom.server.MinecraftServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Commands of which a player may use one pathway, but not another that shares its first arguments or stands beside it. */
final class PathwayPermissionTest {

    private static final List<String> CALLS = new ArrayList<>();

    private final Set<String> permissions = new HashSet<>();
    private final TestClient client = new TestClient("Ann");
    private MinestomImperat<MinestomCommandSource> imperat;

    @BeforeAll
    static void initServer() {
        MinecraftServer.init();
    }

    @BeforeEach
    void registerCommands() {
        CALLS.clear();
        imperat = MinestomImperat.builder(MinecraftServer.process())
                          .permissionChecker((source, permission) -> permission == null || permissions.contains(permission))
                          .build();
        imperat.registerCommand(new DeniedFirst());
        imperat.registerCommand(new DeniedLast());
        imperat.registerCommand(new OnlyFlags());
        imperat.registerCommand(new DeniedReason());
        imperat.registerCommand(new ShortDeniedFirst());
        imperat.registerCommand(new ShortDeniedLast());
        imperat.registerCommand(new FlagsBesideDenied());
        imperat.registerCommand(new NumberBesideDenied());
        imperat.registerCommand(new EveryPathwayRestricted());
        imperat.registerCommand(new Team());
    }

    @AfterEach
    void unregisterCommands() {
        imperat.unregisterAllCommands();
    }

    // ---------------------------------------------------------------- running

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "deniedfirst 5 -silent|short 5 true",
            "deniedfirst -silent 5|short 5 true",
            "deniedfirst 5|short 5 false",
            "deniedlast 5 -silent|short 5 true",
            "deniedlast -silent 5|short 5 true",
            "deniedlast 5|short 5 false",
            "onlyflags -silent|flags true",
            "onlyflags|flags false",
            "deniedreason -silent 5|amount 5 true",
            "deniedreason 5 -silent|amount 5 true",
            "shortdeniedfirst 5 6|long 5 6",
            "shortdeniedlast 5 6|long 5 6",
            "flagsbesidedenied -silent|flags true"
    })
    void aPlayerRunsWhatHeMayUse(String input, String call) {
        assertThat(client.accepts("/" + input)).as("the client accepts it").isTrue();

        client.execute(input);

        assertThat(client.messages).isEmpty();
        assertThat(CALLS).containsExactly(call);
    }

    /** Imperat is asked in the end, so that the player gets its message. */
    @ParameterizedTest
    @CsvSource({
            "deniedfirst 5 6", "deniedfirst 5 6 -silent", "deniedfirst -silent 5 6", "deniedlast 5 6", "deniedreason 5 stolen",
            "shortdeniedfirst 5", "shortdeniedlast 5", "team red disband", "team red reset points"
    })
    void aPlayerIsToldWhatHeMayNotUse(String input) {
        client.execute(input);

        assertThat(CALLS).isEmpty();
        assertThat(client.messages).singleElement().asString().contains("permission");
    }

    @Test
    void thePermissionOpensTheOtherPathway() {
        permissions.add("admin");

        client.execute("deniedfirst 5 6 -silent");
        client.execute("deniedlast -silent 5 6");
        client.execute("team red disband");

        assertThat(client.messages).isEmpty();
        assertThat(CALLS).containsExactly("long 5 6 true", "long 5 6 true", "disband red");
    }

    // ---------------------------------------------------------------- the tree

    @Test
    void theTreeHasWhatOnePathwayNeedsAndAnotherHides() {
        assertThat(client.tree()).contains(
                "deniedfirst{<id?>{<flags?>}, <flags>}",
                "deniedlast{<id?>{<flags?>}, <flags>}",
                "onlyflags{<flags?>}",
                "shortdeniedfirst{<id?>{<n?>}}",
                "shortdeniedlast{<id?>{<n?>}}"
        );

        permissions.add("admin");
        assertThat(client.tree()).contains("deniedfirst{<id?>{<n>{<flags?>}, <flags?>}, <flags>}");
    }

    @Test
    void whatIsBehindADeniedSubcommandStaysHidden() {
        assertThat(client.tree()).contains("team{<team?>{").doesNotContain("reset", "points");

        permissions.add("admin");
        assertThat(client.tree()).contains("team{<team?>{disband, reset{points}}}");
    }

    // ---------------------------------------------------------------- completing

    @ParameterizedTest(name = "[{0}]")
    @CsvSource(ignoreLeadingAndTrailingWhitespace = false, delimiter = '|', value = {
            "/flagsbesidedenied |-silent",
            "/flagsbesidedenied -|-silent",
            "/numberbesidedenied |1,2",
            "/numberbesidedenied 1|1"
    })
    void theClientAsksBesideAnArgumentThatThePlayerDoesNotSee(String input, String offered) {
        assertThat(client.completions(input)).containsExactlyInAnyOrder(offered.split(","));
    }

    /** Nobody sees all the arguments, so none of them can ask for the others. */
    @Test
    void theClientAsksIfEveryArgumentIsHiddenFromSomebody() {
        assertThat(client.node("everypathwayrestricted").children()).isEmpty();
        assertThat(client.completions("/everypathwayrestricted ")).isEmpty();

        permissions.add("mod");
        assertThat(client.node("everypathwayrestricted").children()).hasSize(2);
        assertThat(client.completions("/everypathwayrestricted ")).containsExactlyInAnyOrder("10", "20");
        assertThat(client.completions("/everypathwayrestricted 1")).containsExactly("10");
        assertThat(client.accepts("/everypathwayrestricted 10")).isTrue();
        assertThat(client.accepts("/everypathwayrestricted ten")).isFalse();

        permissions.add("admin");
        assertThat(client.completions("/everypathwayrestricted ")).containsExactlyInAnyOrder("10", "20", "hello");

        permissions.remove("mod");
        assertThat(client.completions("/everypathwayrestricted ")).containsExactly("hello");
    }

    // ---------------------------------------------------------------- the commands

    @RootCommand("deniedfirst")
    public static final class DeniedFirst {

        @Execute
        @Permission("admin")
        public void two(
                MinestomCommandSource source, @Named("id") int id, @Named("n") int n, @Switch("silent") boolean silent
        ) {
            CALLS.add("long " + id + " " + n + " " + silent);
        }

        @Execute
        public void one(MinestomCommandSource source, @Named("id") int id, @Switch("silent") boolean silent) {
            CALLS.add("short " + id + " " + silent);
        }
    }

    @RootCommand("deniedlast")
    public static final class DeniedLast {

        @Execute
        public void one(MinestomCommandSource source, @Named("id") int id, @Switch("silent") boolean silent) {
            CALLS.add("short " + id + " " + silent);
        }

        @Execute
        @Permission("admin")
        public void two(
                MinestomCommandSource source, @Named("id") int id, @Named("n") int n, @Switch("silent") boolean silent
        ) {
            CALLS.add("long " + id + " " + n + " " + silent);
        }
    }

    @RootCommand("onlyflags")
    public static final class OnlyFlags {

        @Execute
        @Permission("admin")
        public void id(MinestomCommandSource source, @Named("id") int id, @Switch("silent") boolean silent) {
        }

        @Execute
        public void flags(MinestomCommandSource source, @Switch("silent") boolean silent) {
            CALLS.add("flags " + silent);
        }
    }

    @RootCommand("deniedreason")
    public static final class DeniedReason {

        @Execute
        @Permission("admin")
        public void reason(
                MinestomCommandSource source, @Named("amount") int amount, @Named("reason") String reason,
                @Switch("silent") boolean silent
        ) {
        }

        @Execute
        public void amount(MinestomCommandSource source, @Named("amount") int amount, @Switch("silent") boolean silent) {
            CALLS.add("amount " + amount + " " + silent);
        }
    }

    /** The denied pathway ends at an argument that the other one only passes. */
    @RootCommand("shortdeniedfirst")
    public static final class ShortDeniedFirst {

        @Execute
        @Permission("admin")
        public void one(MinestomCommandSource source, @Named("id") int id) {
        }

        @Execute
        public void two(MinestomCommandSource source, @Named("id") int id, @Named("n") int n) {
            CALLS.add("long " + id + " " + n);
        }
    }

    @RootCommand("shortdeniedlast")
    public static final class ShortDeniedLast {

        @Execute
        public void two(MinestomCommandSource source, @Named("id") int id, @Named("n") int n) {
            CALLS.add("long " + id + " " + n);
        }

        @Execute
        @Permission("admin")
        public void one(MinestomCommandSource source, @Named("id") int id) {
        }
    }

    @RootCommand("flagsbesidedenied")
    public static final class FlagsBesideDenied {

        @Execute
        @Permission("admin")
        public void id(MinestomCommandSource source, @Named("id") @Suggest("1") int id) {
        }

        @Execute
        public void flags(MinestomCommandSource source, @Switch("silent") boolean silent) {
            CALLS.add("flags " + silent);
        }
    }

    @RootCommand("numberbesidedenied")
    public static final class NumberBesideDenied {

        @Execute
        @Permission("admin")
        public void note(MinestomCommandSource source, @Named("note") @Greedy @Suggest("hello") String note) {
        }

        @Execute
        public void times(MinestomCommandSource source, @Named("times") @Suggest({"1", "2"}) int times) {
        }
    }

    @RootCommand("everypathwayrestricted")
    public static final class EveryPathwayRestricted {

        @Execute
        @Permission("admin")
        public void note(MinestomCommandSource source, @Named("note") @Greedy @Suggest("hello") String note) {
        }

        @Execute
        @Permission("mod")
        public void times(MinestomCommandSource source, @Named("times") @Suggest({"10", "20"}) int times) {
        }
    }

    @RootCommand("team")
    public static final class Team {

        @Execute
        public void show(MinestomCommandSource source, @Named("team") String team) {
        }

        @SubCommand(value = "disband", attachTo = "<team>")
        @Permission("admin")
        public void disband(MinestomCommandSource source, @Named("team") @InheritedArg String team) {
            CALLS.add("disband " + team);
        }

        @SubCommand(value = "reset", attachTo = "<team>")
        @Permission("admin")
        public static final class Reset {

            @Execute
            public void reset(MinestomCommandSource source) {
            }

            @SubCommand("points")
            public void points(MinestomCommandSource source) {
                CALLS.add("points");
            }
        }
    }
}
