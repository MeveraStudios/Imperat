package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.InternalBukkitCommand;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.Objects;
import java.util.stream.Stream;

/** Brigadier hands over the whole line, the command map only what is left of it after a split. */
class BukkitGreedyTextTest {

    @RootCommand("post")
    public static class Post {

        private String lastCall;

        @SubCommand("all")
        public void all(BukkitCommandSource source, @Named("text") @Greedy String text, @Switch("silent") boolean silent) {
            lastCall = "all <" + text + "> " + silent;
        }

        @SubCommand("to")
        public void to(BukkitCommandSource source, @Named("target") String target, @Named("text") @Greedy String text) {
            lastCall = "to " + target + " <" + text + ">";
        }
    }

    private final Post post = new Post();
    private BrigadierHarness dispatcher;
    /** What the command map runs. */
    private InternalBukkitCommand<BukkitCommandSource> bukkitCommand;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        ServerMock server = MockBukkit.mock();
        TestImperatPlugin plugin = MockBukkit.load(TestImperatPlugin.class);
        BukkitImperat<BukkitCommandSource> imperat = plugin.getImperat();
        imperat.registerCommand(post);
        dispatcher = new BrigadierHarness(imperat, "post").withExecute();
        bukkitCommand = new InternalBukkitCommand<>(imperat, Objects.requireNonNull(imperat.getCommand("post")));
        player = server.addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    static Stream<String> texts() {
        return Stream.of("hello world", "hello   world", "\"hello world\"", "it's \"me\" \\o/", "a  \"b  c\"   d", "\"\"");
    }

    @ParameterizedTest
    @MethodSource("texts")
    void brigadierPassesTheTypedText(String text) {
        for (String prefix : new String[]{"", "execute run ", "execute as Alex run "}) {
            assertEquals("all <" + text + "> false", viaBrigadier(prefix + "post all " + text));
            assertEquals("all <" + text + "> true", viaBrigadier(prefix + "post all  " + text + "  -silent"));
            assertEquals("all <" + text + "> true", viaBrigadier(prefix + "post all -silent  " + text));
            assertEquals("to Alex <" + text + ">", viaBrigadier(prefix + "post to Alex  " + text + "  "));
        }
    }

    @ParameterizedTest
    @MethodSource("texts")
    void theCommandMapPassesTheTypedText(String text) {
        assertEquals("all <" + text + "> false", viaCommandMap("post all " + text));
        assertEquals("all <" + text + "> true", viaCommandMap("post all  " + text + "  -silent"));
        assertEquals("to Alex <" + text + ">", viaCommandMap("post to Alex  " + text + "  "));
    }

    /** Paper's command map drops the empty words, so there only the number of spaces is lost. */
    @ParameterizedTest
    @ValueSource(strings = {"\"hello world\"", "it's \"me\" \\o/"})
    void aCommandMapThatDropsEmptyWordsKeepsQuotes(String text) {
        String[] arguments = Stream.of(("all  " + text).split(" ")).filter(word -> !word.isEmpty()).toArray(String[]::new);

        assertEquals("all <" + text + "> false", execute(arguments));
    }

    private String viaBrigadier(String line) {
        post.lastCall = null;
        dispatcher.run(player, line);
        return post.lastCall;
    }

    /** Splits the line like the command map of Spigot. */
    private String viaCommandMap(String line) {
        return execute(line.substring(line.indexOf(' ') + 1).split(" "));
    }

    private String execute(String[] arguments) {
        post.lastCall = null;
        assertTrue(bukkitCommand.execute(player, "post", arguments));
        return post.lastCall;
    }
}
