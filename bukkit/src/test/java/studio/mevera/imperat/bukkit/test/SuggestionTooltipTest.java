package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.AsyncTabListener;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.TooltipSuggestionProvider;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/** What the client shows beside a completion: the tooltip of the suggestion, or else the format of the argument. */
class SuggestionTooltipTest {

    private static final List<studio.mevera.imperat.command.suggestions.Suggestion> KITS = List.of(
            studio.mevera.imperat.command.suggestions.Suggestion.of("archer", "A bow"),
            studio.mevera.imperat.command.suggestions.Suggestion.of("miner")
    );

    public static final class Kits implements TooltipSuggestionProvider<BukkitCommandSource> {

        @Override
        public List<studio.mevera.imperat.command.suggestions.Suggestion> provideSuggestions(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
        ) {
            return KITS;
        }
    }

    public static final class KitDatabase implements TooltipSuggestionProvider<BukkitCommandSource> {

        @Override
        public List<studio.mevera.imperat.command.suggestions.Suggestion> provideSuggestions(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
        ) {
            throw new AssertionError("the asynchronous method is overridden");
        }

        @Override
        public CompletableFuture<List<studio.mevera.imperat.command.suggestions.Suggestion>> provideSuggestionsAsynchronously(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
        ) {
            return CompletableFuture.supplyAsync(() -> KITS);
        }
    }

    @RootCommand("kit")
    public static final class KitCommand {

        @Execute
        public void give(
                BukkitCommandSource source,
                @Named("kit") @SuggestionProvider(Kits.class) String kit,
                @Flag("with") @SuggestionProvider(KitDatabase.class) String with
        ) {
        }
    }

    @RootCommand("bag")
    public static final class BagCommand {

        @Execute
        public void open(
                BukkitCommandSource source,
                @Named("kit") @SuggestionProvider(KitDatabase.class) String kit,
                @Named("size") @Suggest({"10", "20"}) String size
        ) {
        }
    }

    /** The text has nodes that complete it in different ways. */
    @RootCommand("note")
    public static final class NoteCommand {

        @Execute
        public void write(
                BukkitCommandSource source,
                @Named("text") @Optional @Greedy @SuggestionProvider(Kits.class) String text,
                @Flag("with") @SuggestionProvider(Kits.class) String with
        ) {
        }
    }

    public static final class Greetings implements TooltipSuggestionProvider<BukkitCommandSource> {

        @Override
        public List<studio.mevera.imperat.command.suggestions.Suggestion> provideSuggestions(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
        ) {
            return List.of(studio.mevera.imperat.command.suggestions.Suggestion.of("good day", "Until evening"));
        }
    }

    @RootCommand("say")
    public static final class SayCommand {

        @Execute
        public void say(BukkitCommandSource source, @Named("text") @Greedy @SuggestionProvider(Greetings.class) String text) {
        }
    }

    /** Overloads that share a flag have a node for it behind each of them, and more than one may complete a line. */
    @RootCommand("multi")
    public static final class MultiCommand {

        @Execute
        public void number(
                BukkitCommandSource source,
                @Named("n") Integer n,
                @Flag("with") @SuggestionProvider(Kits.class) String with
        ) {
        }

        @Execute
        public void text(
                BukkitCommandSource source,
                @Named("t") @Greedy String t,
                @Flag("with") @SuggestionProvider(Kits.class) String with
        ) {
        }
    }

    /** Names some kits more than once, like a provider that joins several sources. */
    public static final class RepeatedKits implements TooltipSuggestionProvider<BukkitCommandSource> {

        @Override
        public List<studio.mevera.imperat.command.suggestions.Suggestion> provideSuggestions(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
        ) {
            return List.of(
                    studio.mevera.imperat.command.suggestions.Suggestion.of("archer", "A bow"),
                    studio.mevera.imperat.command.suggestions.Suggestion.of("archer", "A bow"),
                    studio.mevera.imperat.command.suggestions.Suggestion.of("miner"),
                    studio.mevera.imperat.command.suggestions.Suggestion.of("miner", "A pickaxe"),
                    studio.mevera.imperat.command.suggestions.Suggestion.of("miner", "Two pickaxes")
            );
        }
    }

    @RootCommand("repeat")
    public static final class RepeatCommand {

        @Execute
        public void give(BukkitCommandSource source, @Named("kit") @SuggestionProvider(RepeatedKits.class) String kit) {
        }
    }

    private ServerMock server;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        player = server.addPlayer("steve");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static void registerCommands(BukkitImperat<BukkitCommandSource> imperat) {
        imperat.registerCommands(new KitCommand(), new BagCommand(), new NoteCommand(), new SayCommand(), new MultiCommand(), new RepeatCommand());
    }

    /** Fails if the client would show a completion more than once. */
    private static Map<String, String> tooltips(List<Suggestion> suggestions) {
        Map<String, String> tooltips = new TreeMap<>();
        for (Suggestion suggestion : suggestions) {
            String tooltip = suggestion.getTooltip() == null ? "none" : suggestion.getTooltip().getString();
            assertEquals(null, tooltips.put(suggestion.getText(), tooltip), suggestions.toString());
        }
        return tooltips;
    }

    private static Map<String, String> expected(String entries) {
        Map<String, String> tooltips = new TreeMap<>();
        Arrays.stream(entries.split(",")).map(entry -> entry.split(":")).forEach(entry -> tooltips.put(entry[0], entry[1]));
        return tooltips;
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'bag '|archer:A bow,miner:<kit>",
            "'bag A'|archer:A bow",
            "'bag x '|10:<size>,20:<size>",
            "'kit x -with '|archer:A bow,miner:none",
            "'kit x -with='|-with=archer:A bow,-with=miner:none",
            "'kit -with=a'|-with=archer:A bow",
            "'note a'|archer:A bow",
            "'note -with a'|archer:A bow",
            "'multi -with=a'|-with=archer:A bow",
            "'multi -with='|-with=archer:A bow,-with=miner:none",
            "'multi x -with=a'|-with=archer:A bow",
            "'multi x y -with=a'|-with=archer:A bow",
            "'repeat '|archer:A bow,miner:A pickaxe",
            "'repeat m'|miner:A pickaxe",
    })
    void brigadierShowsTheTooltipOrTheFormat(String line, String expected) {
        var imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        registerCommands(imperat);

        String command = line.substring(0, line.indexOf(' '));
        assertEquals(expected(expected), tooltips(new BrigadierHarness(imperat, command).suggestions(player, line)));
        assertEquals(expected(expected), tooltips(BrigadierHarness.withNativeTypes(imperat, command).suggestions(player, line)));
    }

    /** Up to Paper 1.20.4, a client that does not get an answer from the event asks a node for the rest of the line. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'bag '|archer:A bow,miner:none",
            "'bag x '|10:none,20:none",
            "'kit x -with=a'|-with=archer:A bow",
            "'note '|-with:none,archer:A bow,miner:none",
            "'note -with q '|archer:A bow,miner:none",
            "'note -with q a'|archer:A bow",
            "'multi 1 -with='|-with=archer:A bow,-with=miner:none",
            "'repeat '|archer:A bow,miner:A pickaxe",
            "'say good d'|good day:Until evening",
    })
    void theNodeForTheRestOfTheLineShowsTheTooltip(String line, String expected) {
        try (var paper = new LegacyPaperServer(server)) {
            registerCommands(paper.imperat("Shop"));
            paper.syncCommands();

            var dispatcher = new CommandDispatcher<>(paper.root());
            assertEquals(expected(expected), tooltips(
                    dispatcher.getCompletionSuggestions(dispatcher.parse(line, player)).join().getList()));
        }
    }

    // ---------------------------------------------------------------- commands in the command map of Paper

    @Test
    void theEventForTabCompletionGetsTheTooltip() {
        PaperCommandsMock.INSTANCE.newDispatcher();
        registerCommands(BukkitImperat.builder(MockBukkit.createMockPlugin("Late")).build());

        try (var paper = new PaperTabCompletion(server)) {
            var event = paper.fire(player, "/bag ", true).join();
            assertTrue(event.isHandled());
            assertEquals(List.of("archer", "miner"), event.getCompletions());
            assertEquals(
                    Arrays.asList(Component.text("A bow"), null),
                    event.completions().stream().map(AsyncTabCompleteEvent.Completion::tooltip).toList()
            );

            assertEquals(List.of("10", "20"), paper.fire(player, "/bag x ", true).join().getCompletions());
            assertEquals(List.of("archer", "miner"), paper.onMainThread(player, "/bag "));
        }
    }

    /** Paper before 1.16.5 has no such class, and a plugin that moves Adventure has another one than the server. */
    @ParameterizedTest
    @ValueSource(strings = {"net.kyori.", "com.destroystokyo.paper.event.server.AsyncTabCompleteEvent$Completion"})
    void theListenerDoesWithoutTheClassesForTooltips(String missing) throws ReflectiveOperationException {
        var loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith(missing)) {
                    throw new ClassNotFoundException(name);
                }
                if (!name.startsWith("studio.mevera.imperat.AsyncTab") && !name.startsWith("studio.mevera.imperat.CompletionTooltips")) {
                    return super.loadClass(name, resolve);
                }
                Class<?> loaded = findLoadedClass(name);
                return loaded != null ? loaded : define(name);
            }

            private Class<?> define(String name) throws ClassNotFoundException {
                try (InputStream classFile = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    byte[] bytes = classFile.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        };

        Class<?> listener = Class.forName(AsyncTabListener.class.getName(), true, loader);
        // Bukkit does this to find the event handlers.
        assertEquals(1, Arrays.stream(listener.getDeclaredMethods()).filter(method -> method.getName().equals("asyncTabComplete")).count());
        var supported = listener.getDeclaredField("SUPPORTS_TOOLTIPS");
        supported.setAccessible(true);
        assertEquals(false, supported.get(null));
    }
}
