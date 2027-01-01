package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.modern.BukkitBrigadierManager;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.List;

/**
 * Completions behind {@code /execute ... run} are the ones the command has on its own, and replace the same text.
 * Everything a suggestion provider learns about the line is about the part of its own command.
 */
class BukkitBrigadierExecuteRunSuggestionTest {

    @RootCommand({"warp", "w"})
    public static class Warp {

        @Execute
        public void go(
                BukkitCommandSource source,
                @Named("name") @Suggest({"home", "market"}) String name,
                @Optional @Named("world") @Suggest({"nether", "end"}) String world,
                @Flag({"delay", "d"}) @Suggest({"5", "50"}) Integer delay,
                @Switch({"silent", "s"}) boolean silent
        ) {
        }

        @SubCommand({"describe", "desc"})
        public void describe(
                BukkitCommandSource source,
                @Named("name") @Suggest({"home", "market"}) String name,
                @Flag("color") @Suggest({"red", "blue"}) String color,
                @Switch("silent") boolean silent,
                @Named("text") @Suggest({"a nice place", "a nice view", "run warp home"}) @Greedy String text
        ) {
        }

        @SubCommand("echo")
        public void echo(
                BukkitCommandSource source,
                @Named("first") @SuggestionProvider(Echo.class) String first,
                @Named("second") @SuggestionProvider(Echo.class) String second
        ) {
        }
    }

    @RootCommand("/pos")
    public static class NamedWithASlash {

        @Execute
        public void set(BukkitCommandSource source, @Named("value") @SuggestionProvider(Echo.class) String value) {
        }
    }

    /** Suggests what it is told about the line. */
    public static final class Echo implements studio.mevera.imperat.providers.SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            return List.of(context.getRootCommandLabelUsed() + context.arguments());
        }
    }

    /** How the versions of the server build the command, and its other labels. */
    enum Backend {
        /** Strings for every argument, and labels that lead to the node of the command. */
        SHARED_TREE {
            @Override
            BrigadierHarness mount(BukkitImperat<BukkitCommandSource> imperat) {
                return withRedirectedLabels(new BrigadierHarness(imperat, "warp"));
            }
        },
        /** The trees of modern Paper, with labels that lead to the node of the command. */
        MODERN_WITH_REDIRECTED_LABELS {
            @Override
            BrigadierHarness mount(BukkitImperat<BukkitCommandSource> imperat) {
                return withRedirectedLabels(new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, "warp"));
            }
        },
        /** Modern Paper as it registers the command: each label is a copy of the node. */
        MODERN_WITH_COPIED_LABELS {
            @Override
            BrigadierHarness mount(BukkitImperat<BukkitCommandSource> imperat) {
                return BrigadierHarness.of(paper(imperat).registeredTree());
            }
        },
        /** Reads lines with a copy of the registered tree. */
        MINECRAFT_26_4 {
            @Override
            BrigadierHarness mount(BukkitImperat<BukkitCommandSource> imperat) {
                return BrigadierHarness.of(paper(imperat).convertedTree());
            }
        },
        /** Paper up to 1.20.4, where every label gets a tree of its own. */
        LEGACY_PAPER {
            @Override
            BrigadierHarness mount(BukkitImperat<BukkitCommandSource> imperat) {
                var manager = new BukkitBrigadierManager<>(imperat);
                var command = imperat.getCommand("warp");
                var paper = new RootCommandNode<PlayerMock>();
                LABELS.forEach(label -> paper.addChild(manager.parseCommandIntoNode(command, label)));
                return BrigadierHarness.of(paper);
            }
        };

        abstract BrigadierHarness mount(BukkitImperat<BukkitCommandSource> imperat);

        private static BrigadierHarness withRedirectedLabels(BrigadierHarness dispatcher) {
            LABELS.stream().filter(label -> !label.equals("warp")).forEach(label -> dispatcher.withLabel(label, "warp"));
            return dispatcher;
        }

        private static PaperTreeModel paper(BukkitImperat<BukkitCommandSource> imperat) {
            var paper = new PaperTreeModel();
            paper.register(new ModernPaperBrigadierManager<>(imperat).parseCommandIntoNode(imperat.getCommand("warp")), "w");
            return paper;
        }
    }

    private static final List<String> LABELS = List.of("warp", "w", "plugin:warp", "plugin:w");
    private static final List<String> PREFIXES = List.of(
            "execute run ",
            "execute as Alex run ",
            "execute as warp run ",
            "execute as run run ",
            "execute as w as run run execute as warp run ",
            "execute everyone run ",
            "return run ",
            "return run execute as warp run ",
            "execute as Alex run return run ",
            "sudo ",
            "sudo sudo ",
            "/",
            "/execute run ",
            "/execute as warp run ",
            "/return run "
    );
    private static final List<String> ARGUMENTS = List.of(
            " ", "  ", " h", " home ", " home n", " home nether ", " home -", " home -d", " home -delay", " home -delay ",
            " home -delay 5", " home -delay 5 ", " home -delay 5 n", " home -delay=", " home -delay=5", " -silent ", " home -silent -d ",
            " home nether -s", " home -silent ", " home  ",
            // Words that look like the beginning of the command.
            " warp ", " warp w", " run warp ", " run warp -", " run -delay ", " w -delay 5 n",
            " d", " desc", " describe ", " desc ", " desc h", " describe home ", " desc home ", " describe home a", " describe home a ",
            " desc home a ni", " describe home a nice ", " desc home -", " desc home -color ", " desc home -color r", " desc home -color red ",
            " desc home -color red a n", " desc home -silent ", " desc home -silent a ", " desc home run ", " desc home run warp ",
            " desc home run warp h", " desc home a -", " desc warp r", " desc run run w",
            " echo ", " echo run ", " echo run warp", " echo warp "
    );

    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        ServerMock server = MockBukkit.mock();
        TestImperatPlugin plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = BukkitImperat.builder(plugin).build();
        imperat.registerCommand(new Warp());
        player = server.addPlayer("Steve");
        server.addPlayer("Alex");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @EnumSource(Backend.class)
    void aRedirectOnlyMovesTheCompletions(Backend backend) {
        BrigadierHarness dispatcher = backend.mount(imperat).withExecute();
        for (String label : LABELS) {
            for (String arguments : ARGUMENTS) {
                String line = label + arguments;
                List<String> own = describe(dispatcher, line, 0);
                for (String prefix : PREFIXES) {
                    assertEquals(own, describe(dispatcher, prefix + line, prefix.length()), prefix + line);
                }
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
            // An argument, its value, an optional argument.
            "'execute run warp ',                         home,              17, 17",
            "'execute run warp h',                        home,              17, 18",
            "'execute as warp run w home n',              nether,            27, 28",
            // A flag, its value, and that behind the equals sign.
            "'return run warp home -',                    -silent,           21, 22",
            "'execute run warp home -delay ',             50,                29, 29",
            "'execute run warp home -delay 5',            50,                29, 30",
            "'execute run warp home -delay 5 n',          nether,            31, 32",
            "'return run warp home -delay=5',             -delay=50,         21, 29",
            // Greedy text, also when it reads like another command, and the flags before it.
            "'execute run warp desc home ',               a nice place,      27, 27",
            "'execute run warp desc home a n',            a nice view,       27, 30",
            "'sudo w describe home run w',                run warp home,     21, 26",
            "'sudo plugin:w home -silent -d ',            5,                 30, 30",
            "'execute run warp desc home -',              -color,            27, 28",
            // What the suggestion provider is told.
            "'execute run warp echo ',                    'warp[echo,  ]',   22, 22",
            "'return run execute run w echo run ',        'w[echo, run,  ]', 34, 34"
    })
    void completionsBehindARedirect(String line, String completion, int start, int end) {
        for (Backend backend : List.of(Backend.SHARED_TREE, Backend.MODERN_WITH_REDIRECTED_LABELS, Backend.MINECRAFT_26_4)) {
            List<String> suggestions = describe(backend.mount(imperat).withExecute(), line, 0);
            String expected = start + ".." + end + " " + completion;
            assertTrue(suggestions.contains(expected), () -> backend + ": " + expected + " is not in " + suggestions);
        }
    }

    @Test
    void onlyTheSlashInFrontOfTheNameIsLeftOut() {
        imperat.registerCommand(new NamedWithASlash());
        BrigadierHarness dispatcher = new BrigadierHarness(imperat, "/pos").withExecute();

        assertEquals(List.of("6..6 /pos[]"), describe(dispatcher, "//pos ", 0));
        assertEquals(List.of("17..17 /pos[]"), describe(dispatcher, "execute run /pos ", 0));
    }

    /** The completions, and the text they replace as seen from the start of the command. */
    private List<String> describe(BrigadierHarness dispatcher, String line, int commandStart) {
        return dispatcher.suggestions(player, line).stream()
                       .map(suggestion -> describe(suggestion, commandStart))
                       .toList();
    }

    private static String describe(Suggestion suggestion, int commandStart) {
        return (suggestion.getRange().getStart() - commandStart) + ".." + (suggestion.getRange().getEnd() - commandStart)
                       + " " + suggestion.getText();
    }
}
