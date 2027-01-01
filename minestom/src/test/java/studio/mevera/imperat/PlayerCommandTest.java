package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import net.minestom.server.MinecraftServer;
import net.minestom.server.command.ConsoleSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.coordinate.Point;
import net.minestom.server.event.player.PlayerPacketEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.listener.TabCompleteListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.TooltipSuggestionProvider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Types commands like a player, with the help of his client, and like the console. */
final class PlayerCommandTest {

    private static final CompletableFuture<List<String>> SLOW_ANSWER = new CompletableFuture<>();

    private final WarpCommand warp = new WarpCommand();
    private final TestClient client = new TestClient("Ann");
    private MinestomImperat<MinestomCommandSource> imperat;

    @BeforeAll
    static void initServer() {
        MinecraftServer.init();
    }

    @BeforeEach
    void startImperat() {
        imperat = MinestomImperat.builder(MinecraftServer.process())
                          .permissionChecker((source, permission) -> permission == null || source.isConsole()
                                  || source.name().equals("Ann") && permission.equals("warp.use"))
                          .build();
        imperat.registerCommand(warp);
    }

    @AfterEach
    void unregisterCommands() {
        imperat.unregisterAllCommands();
    }

    // ---------------------------------------------------------------- completing

    /** A word of the input that the client completes, and what it offers. */
    @ParameterizedTest(name = "[{0}]")
    @CsvSource(ignoreLeadingAndTrailingWhitespace = false, delimiter = '|', value = {
            // arguments
            "/warp set |-silent,-size,home,spawn",
            "/warp set s|spawn",
            "/warp s s|spawn",
            "/warp set spawn |-silent,-size,1,20,300",
            "/warp set spawn 2|20",
            "/warp set spawn 20 |-silent,-size,false,true",
            "/warp set spawn 20 t|true",
            // subcommands beside an argument: the parser of the number refuses these letters
            "/warp |1,15,delete,give,hidden,near,s,set,stack",
            "/warp 1|1,15",
            "/warp de|delete",
            "/warp s|s,set,stack",
            // flags in front of, between and behind arguments
            "/warp set -si|-silent,-size",
            "/warp set spawn -si|-silent,-size",
            "/warp set spawn 20 true |-silent,-size",
            "/warp set spawn 20 true -silent -|-size",
            "/warp set spawn 20 true -size |big,tiny",
            "/warp set spawn 20 -size b|big",
            "/warp set -size big |-silent,home,spawn",
            "/warp delete |-force",
            // types that the client lists itself
            "/warp give |-silent,ITEM_STACK",
            "/warp give stone |-silent",
            "/warp stack |pebble",
            "/warp near |BLOCK_POS",
            "/warp near 1 2 3 |5,50",
            // behind a literal in the middle, and a subcommand that is attached to an argument
            "/move home |to",
            "/move home to |home,spawn",
            "/owner spawn |add,clear",
            "/owner spawn a|add",
            "/owner spawn add |-silent,Ann,Bob",
            "/owner spawn add Ann |-silent"
    })
    void theClientCompletesEveryPartOfACommand(String input, String offered) {
        imperat.registerCommand(new MoveCommand());
        imperat.registerCommand(new OwnerCommand());

        assertThat(client.completions(input)).containsExactlyInAnyOrder(offered.split(","));
    }

    @Test
    void completionsReplaceTheLastWord() {
        assertThat(client.completedLines("/warp set sp")).containsExactly("/warp set spawn");
        assertThat(client.completedLines("/warp set spawn 20 -size b")).containsExactly("/warp set spawn 20 -size big");
    }

    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void theServerDoesNotWaitForASlowProvider() {
        imperat.registerCommand(new SlowCommand());

        // The packet is handled while the answer is still missing. Only then is it given.
        client.whenAsked(() -> SLOW_ANSWER.complete(List.of("late")));

        assertThat(client.completions("/slow ")).containsExactly("late");
    }

    @Test
    void theClientShowsTheTooltipsOfSuggestions() {
        imperat.registerCommand(new KitCommand());

        assertThat(client.tooltips("/kit ")).containsExactly(Map.entry("archer", "A bow"));
        assertThat(client.completions("/kit ")).containsExactly("archer", "miner");
        assertThat(imperat.autoCompleteWithTooltips(imperat.createDummySender(), "kit a\0").join())
                .containsExactly(Suggestion.of("archer", "A bow"));
    }

    @Test
    void aPlayerLearnsNothingAboutWhatHeMayNotUse() {
        assertThat(client.tree()).contains("warp{").doesNotContain("secret");
        assertThat(client.completions("/warp se")).containsExactly("set");

        // Not even if his client asks without a node that tells it to.
        TestClient stranger = new TestClient("Eve");
        assertThat(stranger.tree()).doesNotContain("warp");
        assertThat(stranger.askServer("/warp set ")).isEmpty();
    }

    @Test
    void leavesTheCommandsOfOthersToMinestom() {
        var command = new Command("native");
        command.addSyntax((sender, context) -> {
        }, ArgumentType.Word("word").setSuggestionCallback((sender, context, suggestion) -> suggestion.addEntry(new SuggestionEntry("minestom"))));
        MinecraftServer.getCommandManager().register(command);
        try {
            assertThat(client.completions("/native m")).containsExactly("minestom");
        } finally {
            MinecraftServer.getCommandManager().unregister(command);
        }
    }

    @Test
    void answersOnlyForItsOwnCommands() {
        var other = MinestomImperat.builder(MinecraftServer.process()).permissionChecker((source, permission) -> true).build();
        other.registerCommand(new MoveCommand());
        try {
            assertThat(client.completions("/move home to s")).containsExactly("spawn");
            assertThat(client.completions("/warp set s")).containsExactly("spawn");

            imperat.unregisterAllCommands();
            assertThat(client.completions("/move home to s")).containsExactly("spawn");
        } finally {
            other.unregisterAllCommands();
        }
    }

    @Test
    void stopsListeningWithItsLastCommand() {
        var questions = MinecraftServer.getGlobalEventHandler().getHandle(PlayerPacketEvent.class);
        imperat.registerCommand(new MoveCommand());

        imperat.unregisterCommand("warp");
        assertThat(questions.hasListener()).isTrue();
        imperat.unregisterAllCommands();
        assertThat(questions.hasListener()).isFalse();

        imperat.registerCommand(warp);
        assertThat(client.completions("/warp set s")).containsExactly("spawn");
    }

    /** For those who ask Minestom itself, such as a console with completions. */
    @Test
    void completesThroughMinestom() {
        ConsoleSender console = new ConsoleSender();

        assertThat(suggest(console, "/warp set ")).containsExactly("home", "spawn", "-silent", "-size");
        assertThat(suggest(console, "warp set spawn 2")).containsExactly("20");
        assertThat(suggest(console, "/warp set spawn 20 true -size b")).containsExactly("big");

        var suggestion = TabCompleteListener.getSuggestion(console, "/warp set spawn ");
        assertThat(suggestion).isNotNull();
        assertThat(suggestion.getStart()).isEqualTo("/warp set spawn ".length());
        assertThat(suggestion.getLength()).isZero();
    }

    private static List<String> suggest(ConsoleSender sender, String line) {
        var suggestion = TabCompleteListener.getSuggestion(sender, line);
        return suggestion == null ? List.of() : suggestion.getEntries().stream().map(SuggestionEntry::getEntry).toList();
    }

    // ---------------------------------------------------------------- running

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "warp 15|[15]",
            "warp set spawn|[spawn, 1, false, false, big]",
            "warp s spawn 20|[spawn, 20, false, false, big]",
            "warp set spawn 20 true|[spawn, 20, true, false, big]",
            "warp set spawn 20 true -silent -size tiny|[spawn, 20, true, true, tiny]",
            "warp set -silent spawn -size tiny 20|[spawn, 20, false, true, tiny]",
            "warp delete|[delete, false]",
            "warp delete -force|[delete, true]",
            "warp stack pebble|[stack, pebble]"
    })
    void playersAndTheConsoleRunTheSamePathways(String input, String expected) {
        assertThat(client.accepts("/" + input)).as("the client accepts it").isTrue();
        client.execute(input);
        assertThat(client.messages).isEmpty();
        assertThat(warp.calls).singleElement().hasToString(expected);

        warp.calls.clear();
        MinecraftServer.getCommandManager().execute(MinecraftServer.getCommandManager().getConsoleSender(), input);
        assertThat(warp.calls).singleElement().hasToString(expected);
    }

    @Test
    void runsWhatMinestomHasNoSubcommandFor() {
        var move = new MoveCommand();
        var owner = new OwnerCommand();
        imperat.registerCommand(move);
        imperat.registerCommand(owner);

        client.execute("move home to spawn");
        client.execute("owner spawn add Ann -silent");
        client.execute("owner spawn clear");

        assertThat(client.messages).isEmpty();
        assertThat(move.calls).containsExactly("home to spawn");
        assertThat(owner.calls).containsExactly("spawn add Ann true", "clear");
    }

    @Test
    void wrongInputIsReported() {
        for (String input : List.of("warp nope", "warp set spawn many", "warp set spawn 20 true -size", "warp set spawn 20 true more")) {
            client.messages.clear();
            client.execute(input);
            assertThat(client.messages).as(input).isNotEmpty();
        }
        assertThat(warp.calls).isEmpty();
        assertThat(client.accepts("/warp nope")).isFalse();
    }

    @RootCommand("warp")
    @Permission("warp.use")
    public static final class WarpCommand {

        private final List<List<Object>> calls = new ArrayList<>();

        @Execute
        public void page(MinestomCommandSource source, @Named("page") @Suggest({"1", "15"}) int page) {
            calls.add(List.of(page));
        }

        @SubCommand({"set", "s"})
        public void set(
                MinestomCommandSource source, @Named("name") @Suggest({"home", "spawn"}) String name,
                @Named("radius") @Default("1") @Suggest({"1", "20", "300"}) int radius, @Named("cosy") @Optional Boolean cosy,
                @Switch("silent") boolean silent, @Flag("size") @Default("big") @Suggest({"big", "tiny"}) String size
        ) {
            calls.add(Arrays.asList(name, radius, cosy, silent, size));
        }

        @SubCommand("delete")
        public void delete(MinestomCommandSource source, @Switch("force") boolean force) {
            calls.add(List.of("delete", force));
        }

        @SubCommand("give")
        public void give(MinestomCommandSource source, @Named("item") ItemStack item, @Switch("silent") boolean silent) {
        }

        @SubCommand("stack")
        public void stack(MinestomCommandSource source, @Named("stack") @Suggest("pebble") String stack) {
            calls.add(List.of("stack", stack));
        }

        @SubCommand("near")
        public void near(
                MinestomCommandSource source, @Named("position") Point position,
                @Named("distance") @Suggest({"5", "50"}) int distance
        ) {
        }

        @SubCommand("hidden")
        public void hidden(MinestomCommandSource source, @Named("text") @Greedy String text) {
        }

        @SubCommand("secret")
        @Permission("warp.secret")
        public static final class SecretCommand {

            @Execute
            public void secret(MinestomCommandSource source, @Named("code") @Suggest("1234") int code) {
            }
        }
    }

    @RootCommand("moves")
    public static final class MoveCommand {

        private final List<String> calls = new ArrayList<>();

        @PathwayCommand("move <from> to <target>")
        public void move(MinestomCommandSource source, @Suggest({"home", "spawn"}) String from, @Suggest({"home", "spawn"}) String target) {
            calls.add(from + " to " + target);
        }
    }

    @RootCommand("owner")
    public static final class OwnerCommand {

        private final List<String> calls = new ArrayList<>();

        @Execute
        public void show(MinestomCommandSource source, @Named("warp") String warp) {
            calls.add(warp);
        }

        @SubCommand(value = "add", attachTo = "<warp>")
        public void add(
                MinestomCommandSource source, @Named("warp") @InheritedArg String warp,
                @Named("player") @Suggest({"Ann", "Bob"}) String player, @Switch("silent") boolean silent
        ) {
            calls.add(warp + " add " + player + " " + silent);
        }

        @SubCommand(value = "clear", attachTo = "<warp>")
        public void clear(MinestomCommandSource source) {
            calls.add("clear");
        }
    }

    @RootCommand("kit")
    public static final class KitCommand {

        @Execute
        public void give(MinestomCommandSource source, @Named("kit") @SuggestionProvider(KitProvider.class) String kit) {
        }
    }

    public static final class KitProvider implements TooltipSuggestionProvider<MinestomCommandSource> {

        @Override
        public List<Suggestion> provideSuggestions(
                SuggestionContext<MinestomCommandSource> context, Argument<MinestomCommandSource> argument
        ) {
            return List.of(Suggestion.of("archer", "A bow"), Suggestion.of("miner"));
        }
    }

    @RootCommand("slow")
    public static final class SlowCommand {

        @Execute
        public void slow(MinestomCommandSource source, @Named("value") @SuggestionProvider(SlowProvider.class) String value) {
        }
    }

    public static final class SlowProvider implements studio.mevera.imperat.providers.SuggestionProvider<MinestomCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<MinestomCommandSource> context, Argument<MinestomCommandSource> parameter) {
            return SLOW_ANSWER.join();
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<MinestomCommandSource> context, Argument<MinestomCommandSource> parameter
        ) {
            return SLOW_ANSWER;
        }
    }
}
