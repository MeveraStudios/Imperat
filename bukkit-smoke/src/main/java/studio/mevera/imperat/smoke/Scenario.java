package studio.mevera.imperat.smoke;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A command line, and what the test commands have to answer when the console runs it.
 *
 * @param answer the expected answer, or {@code null} when the server has to accept the line and Imperat to refuse it
 */
record Scenario(@NotNull String name, @NotNull String line, @Nullable String answer) {

    static final Scenario PING = new Scenario("subcommand", "smoke ping", "ping");

    /** For {@link SmokeCommand}. */
    static final List<Scenario> SMOKE = List.of(
            PING,
            new Scenario("root-alias", "smk ping", "ping"),
            new Scenario("subcommand-alias", "smoke pong", "ping"),
            new Scenario("overload-number", "smoke overload 5", "overload number=5"),
            new Scenario("overload-text", "smoke overload five", "overload text=five"),
            new Scenario("greedy-omitted", "smoke say", "say silent=false message=null"),
            new Scenario("greedy", "smoke say hello big world", "say silent=false message=hello big world"),
            new Scenario("greedy-as-typed", "smoke say \"hello world\" it's \\o/", "say silent=false message=\"hello world\" it's \\o/"),
            new Scenario("greedy-after-switch", "smoke say -silent hello world", "say silent=true message=hello world"),
            new Scenario("greedy-omitted-after-switch", "smoke say -silent", "say silent=true message=null"),
            new Scenario("flags-omitted", "smoke give apple", "give item=apple receiver=null amount=null silent=false"),
            new Scenario("flags-after-arguments", "smoke give apple bob -amount 5 -silent",
                    "give item=apple receiver=bob amount=5 silent=true"),
            new Scenario("flags-before-arguments", "smoke give -silent -amount 5 apple bob",
                    "give item=apple receiver=bob amount=5 silent=true"),
            new Scenario("flags-between-arguments", "smoke give apple -amount 5 bob -silent",
                    "give item=apple receiver=bob amount=5 silent=true"),
            new Scenario("multi-token-argument", "smoke offset 1 -2 3.5 home", "offset 1.0 -2.0 3.5 label=home"),
            new Scenario("multi-token-flag-value", "smoke drop apple -at 1 -2 3.5", "drop item=apple at=1.0 -2.0 3.5"),
            new Scenario("multi-token-flag-value-before-argument", "smoke drop -at 1 -2 3.5 apple", "drop item=apple at=1.0 -2.0 3.5"),
            new Scenario("mapped-argument", "smoke warp spawn", "warp spawn"),
            new Scenario("mapped-argument-unknown", "smoke warp nowhere", null),
            new Scenario("unknown-player", "smoke player NobodyIsOnline", null),
            new Scenario("permission-granted", "smoke secret", "secret"),
            new Scenario("only-for-the-console", "smoke maintenance", "maintenance"),
            new Scenario("beside-an-argument-for-players", "smokefly status", "fly status"),
            new Scenario("flag-beside-an-argument-for-players", "smokefly status -brief", "fly status brief"),
            new Scenario("handler-returns-failed-future", "smoke future", "future failed: expected")
    );

    /** The command map of Paper drops additional spaces before any command sees them, so only Brigadier passes these. */
    static final Scenario GREEDY_SPACES =
            new Scenario("greedy-spaces", "smoke say -silent  hello   big  world", "say silent=true message=hello   big  world");

    /** Lines that another command hands to {@link SmokeCommand}. */
    static final List<Scenario> EXECUTE_RUN = List.of(
            new Scenario("execute-run", "execute run smoke ping", "ping"),
            new Scenario("execute-run-namespaced-alias", "execute run imperatsmoke:smk ping", "ping"),
            new Scenario("execute-run-flag-value", "execute run smoke give -amount 5 apple bob",
                    "give item=apple receiver=bob amount=5 silent=false"),
            new Scenario("return-run", "return run smoke ping", "ping"),
            new Scenario("return-run-execute-run-flag-value", "return run execute run smk give -amount 5 apple bob",
                    "give item=apple receiver=bob amount=5 silent=false")
    );

    /** For {@link ToggleCommand}. */
    static final List<Scenario> TOGGLE = List.of(
            new Scenario("argument-named-switch", "smoketoggle lamp", "toggle switch=lamp delay=null silent=false"),
            new Scenario("argument-named-switch-before-flags", "smoketoggle lamp -silent -delay 5",
                    "toggle switch=lamp delay=5 silent=true"),
            new Scenario("argument-named-switch-after-flags", "smoketoggle -delay 5 -silent lamp",
                    "toggle switch=lamp delay=5 silent=true"),
            new Scenario("root-flags-with-alias", "smktoggle -delay 5 lamp -silent", "toggle switch=lamp delay=5 silent=true")
    );

    /** For {@link TypesCommand}. Clients mark some of these values as wrong, but the server has to leave that to Imperat. */
    static final List<Scenario> TYPES = List.of(
            new Scenario("registered-type", "smoketypes percent 50 home", "percent 50 label=home"),
            new Scenario("registered-type-refuses-value", "smoketypes percent 150 home", "percent 150 label=home"),
            new Scenario("registered-type-for-several-words", "smoketypes spot 1 ~ -3 home", "spot 1 ~ -3 label=home"),
            new Scenario("registered-type-for-several-words-refuses-value", "smoketypes spot 1 x -3 home", "spot 1 x -3 label=home"),
            new Scenario("registered-type-for-several-words-beside-argument", "smoketypes send 5 1 ~ -3 home",
                    "send amount=5 spot=1 ~ -3 label=home"),
            new Scenario("argument-beside-registered-type-for-several-words", "smoketypes send bob letter 7",
                    "send receiver=bob mail=letter copies=7"),
            new Scenario("registered-type-with-native-suggestions", "smoketypes targets @e[type=cow]", "targets @e[type=cow]")
    );
}
