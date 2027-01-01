package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.DetailedTrees;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.backend.modern.argument.PaperArgumentTypes;
import studio.mevera.imperat.backend.modern.argument.PaperBukkitArgumentType;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.ArgumentBuilder;
import studio.mevera.imperat.command.arguments.FlagArgumentBuilder;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/** A client only waits for the answer to one question, so it must never have two at the same position. */
class BukkitBrigadierSingleQuestionTest {

    @RootCommand("ban")
    public static final class BanCommand {

        @Execute
        public void ban(
                BukkitCommandSource source,
                @Named("who") @Suggest({"anna", "bob"}) String who,
                @Flag("reason") @Suggest("spam") String reason,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @RootCommand("kit")
    public static final class KitCommand {

        @Execute
        public void kit(BukkitCommandSource source, @Named("kit") @Suggest({"pvp", "pve"}) String kit, @Switch("silent") boolean silent) {
        }

        @SubCommand("list")
        public void list(BukkitCommandSource source, @Switch("all") boolean all) {
        }
    }

    @RootCommand("pay")
    public static final class PayCommand {

        @Execute
        public void amount(BukkitCommandSource source, @Named("amount") @Suggest({"1", "2"}) Integer amount) {
        }

        @Execute
        public void other(BukkitCommandSource source, @Named("who") @Suggest("red") String who, @Named("why") @Suggest("gift") String why) {
        }
    }

    @RootCommand("note")
    public static final class NoteCommand {

        @Execute
        public void note(
                BukkitCommandSource source,
                @Named("topic") @Suggest("shop") String topic,
                @Optional @Greedy @Named("text") @Suggest("closed today") String text,
                @Flag("color") @Suggest("red") String color,
                @Switch("loud") boolean loud
        ) {
        }
    }

    @RootCommand("warp")
    public static final class WarpCommand {

        @Execute
        public void warp(
                BukkitCommandSource source,
                @Optional @Named("where") @Suggest("spawn") String where,
                @Optional @Named("count") @Suggest("3") Integer count,
                @Flag("at") @Suggest("1 2 3 4") QuadCoord at,
                @Flag("name") @Suggest("home") String name
        ) {
        }

        @SubCommand("set")
        public void set(BukkitCommandSource source, @Named("name") @Suggest("home") String name) {
        }
    }

    @RootCommand("guard")
    public static final class GuardCommand {

        @Execute
        public void guard(
                BukkitCommandSource source,
                @Named("who") @Permission("argument") @Suggest({"anna", "bob"}) String who,
                @Flag("reason") @Permission("flag") @Suggest("spam") String reason,
                @Switch("silent") @Permission("flag") boolean silent
        ) {
        }

        @Execute
        public void guard(BukkitCommandSource source, @Switch("silent") @Permission("flag") boolean silent) {
        }
    }

    @RootCommand("give")
    public static final class NativeTypesCommand {

        @Execute
        public void mode(BukkitCommandSource source, @Optional @Named("mode") GameMode mode, @Switch("silent") boolean silent) {
        }

        @Execute
        public void world(BukkitCommandSource source, @Named("world") World world, @Named("who") @Suggest("anna") String who) {
        }

        @Execute
        public void text(BukkitCommandSource source, @Named("text") @Suggest("all") String text, @Named("a") Integer a, @Named("b") Integer b) {
        }
    }

    @RootCommand("solo")
    public static final class SoloCommand {

        @Execute
        public void solo(BukkitCommandSource source, @Named("who") @Suggest("anna") String who) {
        }
    }

    @RootCommand("duo")
    public static final class DuoCommand {

        @Execute
        public void who(BukkitCommandSource source, @Named("who") @Suggest("anna") String who) {
        }

        @Execute
        public void times(BukkitCommandSource source, @Named("times") @Suggest("5") Integer times, @Named("why") String why) {
        }
    }

    @RootCommand("speed")
    public static final class SpeedCommand {

        @Execute
        public void own(Player source, @Named("speed") @Suggest("5") Integer speed, @Switch("keep") boolean keep) {
        }

        @Execute
        public void other(BukkitCommandSource source, @Named("who") @Suggest("anna") String who, @Named("speed") @Suggest("5") Integer speed) {
        }
    }

    private record Seller() {
    }

    private record Judge() {
    }

    @RootCommand("case")
    public static final class CaseCommand {

        @Execute
        public void price(Seller source, @Named("price") @Suggest("5") Integer price) {
        }

        @Execute
        public void judge(Judge source, @Named("who") @Suggest("anna") String who, @Named("verdict") @Suggest("guilty") String verdict) {
        }
    }

    private static final IllegalStateException FAILURE = new IllegalStateException("database is down");
    private static final AtomicInteger ASKED = new AtomicInteger();

    public static final class Broken implements SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            ASKED.incrementAndGet();
            throw FAILURE;
        }
    }

    public static final class Slow implements SuggestionProvider<BukkitCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument) {
            throw new AssertionError("answers asynchronously");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
        ) {
            ASKED.incrementAndGet();
            return CompletableFuture.supplyAsync(
                    () -> List.of("late"), CompletableFuture.delayedExecutor(20, TimeUnit.MILLISECONDS));
        }
    }

    @RootCommand("faulty")
    public static final class FaultyCommand {

        @Execute
        public void number(
                BukkitCommandSource source,
                @Named("number") @studio.mevera.imperat.annotations.types.SuggestionProvider(Broken.class) Integer number
        ) {
        }

        @Execute
        public void word(
                BukkitCommandSource source,
                @Named("word") @studio.mevera.imperat.annotations.types.SuggestionProvider(Slow.class) String word,
                @Named("more") String more,
                @Switch("silent") boolean silent
        ) {
        }
    }

    private ServerMock server;
    private BukkitImperat<BukkitCommandSource> imperat;
    private List<PlayerMock> players;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        var plugin = MockBukkit.load(TestImperatPlugin.class);
        imperat = BukkitImperat.builder(plugin)
                          .argType(QuadCoord.class, new QuadCoordArgumentType())
                          .sourceProvider(Seller.class, SourceProvider.onlyFor(source -> has(source, "flag"), source -> new Seller()))
                          .sourceProvider(Judge.class, SourceProvider.onlyFor(source -> has(source, "argument"), source -> new Judge()))
                          .build();
        players = List.of(server.addPlayer("Nothing"), server.addPlayer("Flag"), server.addPlayer("Argument"), server.addPlayer("Both"));
        players.get(1).addAttachment(plugin, "flag", true);
        players.get(2).addAttachment(plugin, "argument", true);
        players.get(3).addAttachment(plugin, "flag", true);
        players.get(3).addAttachment(plugin, "argument", true);
    }

    private static boolean has(BukkitCommandSource source, String permission) {
        return source.origin().hasPermission(permission);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private RootCommandNode<PlayerMock> tree(String command) {
        return new BrigadierHarness(manager(), imperat, command).root();
    }

    private RootCommandNode<PlayerMock> detailedTree(String command) {
        var root = new RootCommandNode<PlayerMock>();
        root.addChild(DetailedTrees.detailedTree(manager(), Objects.requireNonNull(imperat.getCommand(command))));
        return root;
    }

    private BaseBrigadierManager<BukkitCommandSource> manager() {
        return new ModernPaperBrigadierManager<>(imperat);
    }

    private static List<AskingClient> clients(PlayerMock player, RootCommandNode<PlayerMock> tree) {
        return List.of(AskingClient.of(player, tree), AskingClient.withEqualTypes(player, tree));
    }

    private void showsWhatTheServerAnswers(String command, int words, String... vocabulary) {
        showsWhatTheServerAnswers(Set.of(), command, words, vocabulary);
    }

    /** @param completedByClient what the client adds by itself, maybe also where it does not fit */
    private void showsWhatTheServerAnswers(Set<String> completedByClient, String command, int words, String... vocabulary) {
        var tree = tree(command);
        var detailedTree = detailedTree(command);
        for (PlayerMock player : players) {
            var ideal = AskingClient.withRoomForAll(player, detailedTree);
            for (AskingClient client : clients(player, tree)) {
                assertEquals(List.of(), client.positionsWithSeveralQuestions(), command);
                for (String line : lines(command + " ", words, vocabulary)) {
                    String situation = player.getName() + " '" + line + "'";
                    assertEquals(ideal.answerOfServer(line), client.answerOfServer(line), situation);

                    var window = client.complete(line);
                    var expected = ideal.complete(line).completions();
                    assertNotNull(window.completions(), situation);
                    assertEquals(expected, window.completions().stream()
                                                   .filter(shown -> expected.contains(shown) || !completedByClient.contains(shown))
                                                   .toList(), situation);
                }
            }
        }
    }

    /** Every line of up to {@code words} of these words, each followed by a word that has not been typed yet or just begun. */
    private static List<String> lines(String start, int words, String... vocabulary) {
        List<String> lines = new ArrayList<>(List.of(start, start + "-"));
        for (String word : vocabulary) {
            lines.add(start + word);
            lines.add(start + word.charAt(0));
            if (words > 1) {
                lines.addAll(lines(start + word + " ", words - 1, vocabulary));
            }
        }
        return lines.stream().distinct().toList();
    }

    @Test
    void flagsBesideAnArgument() {
        imperat.registerCommand(new BanCommand());
        showsWhatTheServerAnswers("ban", 4, "bob", "-reason", "spam", "-silent", "-r=spam");
    }

    @Test
    void switchBesideASubcommand() {
        imperat.registerCommand(new KitCommand());
        showsWhatTheServerAnswers("kit", 3, "pvp", "list", "-silent", "-all");
    }

    @Test
    void overloadsWithOtherArguments() {
        imperat.registerCommand(new PayCommand());
        showsWhatTheServerAnswers("pay", 3, "1", "red", "gift");
    }

    @Test
    void optionalTextBesideFlags() {
        imperat.registerCommand(new NoteCommand());
        showsWhatTheServerAnswers("note", 4, "shop", "closed", "-color", "red", "-loud");
    }

    @Test
    void optionalArgumentsAndFlagsWithSeveralValues() {
        imperat.registerCommand(new WarpCommand());
        showsWhatTheServerAnswers("warp", 4, "spawn", "3", "-at", "-name", "home", "set");
    }

    @Test
    void nativeTypesOfPaper() {
        imperat.config().registerArgType(GameMode.class, PaperBukkitArgumentType.of(GameMode.class, PaperArgumentTypes.gameMode()));
        imperat.config().registerArgType(World.class, PaperBukkitArgumentType.of(World.class, PaperArgumentTypes.world()));
        imperat.registerCommand(new NativeTypesCommand());
        showsWhatTheServerAnswers(
                Set.of("adventure", "creative", "spectator", "survival"),
                "give", 3, "creative", "minecraft:overworld", "anna", "-silent", "all", "1"
        );
    }

    @Test
    void everyProviderIsAskedOnceAndMayFail() {
        List<Throwable> handled = new ArrayList<>();
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> handled.add(error));
        imperat.registerCommand(new FaultyCommand());
        for (AskingClient client : clients(players.get(0), tree("faulty"))) {
            ASKED.set(0);
            handled.clear();

            assertEquals(List.of("-silent", "<number>", "late"), client.complete("faulty ").completions());
            assertEquals(2, ASKED.get());
            assertEquals(List.of(FAILURE), handled);
        }
    }

    @Test
    void playersWhoOnlySeeSomeOfThem() {
        imperat.registerCommand(new GuardCommand());
        showsWhatTheServerAnswers("guard", 3, "bob", "-reason", "spam", "-silent");
    }

    /** To the server two nodes are the same whether they ask or not, and then it only sends one of them. */
    @Test
    void theSameArgumentOfAnotherCommand() {
        imperat.registerCommand(new SoloCommand());
        imperat.registerCommand(new DuoCommand());
        for (List<String> order : List.of(List.of("solo", "duo"), List.of("duo", "solo"))) {
            var root = new RootCommandNode<PlayerMock>();
            order.forEach(command -> tree(command).getChildren().forEach(root::addChild));
            for (AskingClient client : clients(players.get(0), root)) {
                assertEquals(List.of("anna"), client.complete("solo ").completions());
                assertEquals(List.of("5", "anna"), client.complete("duo ").completions());
            }
        }
    }

    @Test
    void everyArgumentKeepsItsNameIfOneNodeIsThereForAllPlayers() {
        imperat.registerCommand(new BanCommand());
        imperat.registerCommand(new KitCommand());
        imperat.registerCommand(new PayCommand());
        imperat.registerCommand(new WarpCommand());
        imperat.registerCommand(new SpeedCommand());

        assertEquals(Set.of("who", "switch", "flag"), namesAfter("ban"));
        assertEquals(Set.of("list", "kit", "switch", "flag"), namesAfter("kit"));
        assertEquals(Set.of("amount", "who"), namesAfter("pay"));
        assertEquals(Set.of("where", "set", "switch", "flag", "flag_2"), namesAfter("warp"));
        assertEquals(Set.of("speed", "who", "switch", "flag"), namesAfter("speed"));
    }

    /** With either permission alone, a player sees only one of the two, so neither can ask for the other. */
    @Test
    void anArgumentIsThereTwiceIfNoNodeIsThereForAllPlayers() {
        imperat.registerCommand(new GuardCommand());

        assertEquals(Set.of("who", "switch", "flag", "flag_2"), namesAfter("guard"));
        assertEquals(List.of(), visibleAfter("guard", players.get(0)));
        assertEquals(List.of("switch", "flag_2"), visibleAfter("guard", players.get(1)));
        assertEquals(List.of("who"), visibleAfter("guard", players.get(2)));
        assertEquals(List.of("who", "switch", "flag"), visibleAfter("guard", players.get(3)));
    }

    private Set<String> namesAfter(String command) {
        return tree(command).getChild(command).getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet());
    }

    private List<String> visibleAfter(String command, PlayerMock player) {
        return tree(command).getChild(command).getChildren().stream()
                       .filter(node -> node.canUse(player)).map(CommandNode::getName).toList();
    }

    @Test
    void overloadsForOtherSenders() {
        imperat.registerCommand(new SpeedCommand());
        showsWhatTheServerAnswers("speed", 3, "5", "anna", "-keep");
    }

    @Test
    void overloadsForDifferentPlayers() {
        imperat.registerCommand(new CaseCommand());
        showsWhatTheServerAnswers("case", 2, "5", "anna", "guilty");

        assertEquals(Set.of("who", "price", "price_2"), namesAfter("case"));
    }

    /** Commands of all shapes, in which everything may need a permission. */
    @Test
    void anyCommand() {
        int built = 0;
        for (int seed = 0; seed < 200; seed++) {
            Command<BukkitCommandSource> command = anyCommand("any" + seed, new Random(seed));
            try {
                imperat.registerSimpleCommand(command);
            } catch (AmbiguousCommandException ignored) {
                continue;
            }
            built++;
            showsWhatTheServerAnswers(command.getName(), 2, "word", "1", "-one", "-two", "sub");
        }
        assertTrue(built > 100, "only " + built + " of the commands are possible");
    }

    private Command<BukkitCommandSource> anyCommand(String name, Random random) {
        var command = Command.create(imperat, name);
        for (int overload = random.nextInt(2); overload >= 0; overload--) {
            command.pathway(anyPathway(random));
        }
        if (random.nextInt(3) == 0) {
            command.subCommand(Command.create(imperat, "sub").pathway(anyPathway(random)).build());
        }
        Command<BukkitCommandSource> built = command.build();
        built.setIgnoreACPermissions(random.nextInt(10) == 0);
        return built;
    }

    private static CommandPathway.Builder<BukkitCommandSource> anyPathway(Random random) {
        List<ArgumentBuilder<BukkitCommandSource, ?>> arguments = new ArrayList<>();
        int required = random.nextInt(3);
        int count = required + random.nextInt(3);
        for (int index = 0; index < count; index++) {
            boolean optional = index >= required;
            String name = "abc".charAt(random.nextInt(3)) + "" + index;
            ArgumentBuilder<BukkitCommandSource, ?> argument = switch (random.nextInt(index == count - 1 ? 5 : 4)) {
                case 0 -> optional ? Argument.optionalInt(name) : Argument.requiredInt(name);
                case 1 -> optional
                                  ? Argument.optional(name, new QuadCoordArgumentType())
                                  : Argument.required(name, new QuadCoordArgumentType());
                case 4 -> optional ? Argument.optionalGreedy(name) : Argument.requiredGreedy(name);
                default -> optional ? Argument.optionalText(name) : Argument.requiredText(name);
            };
            if (random.nextInt(4) > 0) {
                argument.suggest("word" + name, "1" + index);
            }
            arguments.add(argument.permission(anyPermission(random)));
        }

        List<FlagArgumentBuilder<BukkitCommandSource, ?>> flags = new ArrayList<>();
        if (random.nextBoolean()) {
            flags.add(Argument.flagSwitch("one"));
        }
        if (random.nextBoolean()) {
            flags.add(Argument.<BukkitCommandSource, String>flag("two", ArgumentTypes.string())
                              .suggestForInputValue(SuggestionProvider.staticSuggestions("value")));
        }
        flags.forEach(flag -> flag.permission(anyPermission(random)));

        return CommandPathway.<BukkitCommandSource>builder()
                       .argBuilders(arguments)
                       .withFlags(flags.stream().map(FlagArgumentBuilder::build).collect(Collectors.toSet()))
                       .permission(anyPermission(random))
                       .execute((source, context) -> {
                       });
    }

    private static PermissionsData anyPermission(Random random) {
        return switch (random.nextInt(10)) {
            case 0, 1 -> PermissionsData.of("flag");
            case 2, 3 -> PermissionsData.of("argument");
            case 4 -> PermissionsData.of("flag", "argument");
            case 5 -> PermissionsData.fromText("flag|argument");
            default -> PermissionsData.empty();
        };
    }
}
