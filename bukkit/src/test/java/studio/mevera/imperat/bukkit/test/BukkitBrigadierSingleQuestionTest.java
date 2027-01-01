package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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

    @RootCommand("mail")
    public static final class MailCommand {

        @Execute
        public void byId(BukkitCommandSource source, @Named("id") @Suggest("7") Integer id, @Named("text") @Suggest("hi") String text) {
        }

        @Execute
        public void toGroup(
                BukkitCommandSource source,
                @Named("group") @Suggest("vip") String group,
                @Named("title") @Suggest("news") String title,
                @Named("when") @Suggest({"now", "later"}) String when
        ) {
        }
    }

    /** To the client, all first arguments are the same word. */
    @RootCommand("give")
    public static final class GiveCommand {

        public enum Mode {
            on, off
        }

        @Execute
        public void mode(BukkitCommandSource source, @Named("mode") Mode mode) {
        }

        @Execute
        public void item(
                BukkitCommandSource source,
                @Named("item") @Suggest("apple") String item,
                @Named("amount") @Suggest("64") Integer amount,
                @Switch("silent") boolean silent
        ) {
        }

        @SubCommand("speed")
        public void speed(BukkitCommandSource source, @Named("mode") Mode mode, @Named("speed") @Suggest("fast") String speed) {
        }

        @SubCommand("speed")
        public void speed(
                BukkitCommandSource source,
                @Named("item") @Suggest("apple") String item,
                @Named("amount") @Suggest("64") Integer amount,
                @Named("reason") @Suggest("fun") String reason
        ) {
        }

        @SubCommand("item")
        public void item(BukkitCommandSource source, @Named("mode") Mode mode, @Named("item") @Suggest("minecraft:gold") String item) {
        }

        @SubCommand("item")
        public void item(
                BukkitCommandSource source,
                @Named("name") @Suggest("apple") String name,
                @Named("amount") @Suggest("64") Integer amount,
                @Named("type") @Suggest("minecraft:gold") String type
        ) {
        }

        @SubCommand("player")
        public void player(BukkitCommandSource source, @Named("name") @Suggest("apple") String name) {
        }

        @SubCommand("player")
        public void player(BukkitCommandSource source, @Named("player") Player player, @Named("amount") @Suggest("64") Integer amount) {
        }
    }

    /** Only some players see the text, so the number asks for it. */
    @RootCommand("team")
    public static final class TeamCommand {

        @Execute
        public void page(BukkitCommandSource source, @Named("page") @Suggest("1") Integer page) {
        }

        @Execute
        public void group(
                BukkitCommandSource source,
                @Permission("argument") @Named("group") @Suggest("red") String group,
                @Named("role") @Suggest("member") String role
        ) {
        }
    }

    /** Both arguments called {@code who} share a node, which starts as that of the number. */
    @RootCommand("find")
    public static final class FindCommand {

        @Execute
        public void price(BukkitCommandSource source, @Named("price") @Suggest("9") Double price, @Named("count") Integer count) {
        }

        @Execute
        public void number(BukkitCommandSource source, @Named("who") @Suggest("7") Integer who) {
        }

        @Execute
        public void name(
                BukkitCommandSource source,
                @Named("who") @Suggest("anna") String who,
                @Named("where") @Suggest("nether") String where,
                @Named("when") @Suggest("now") String when
        ) {
        }
    }

    /** The name that the node for switches has too. */
    @RootCommand("toggle")
    public static final class ToggleCommand {

        @Execute
        public void toggle(
                BukkitCommandSource source,
                @Named("switch") @Suggest({"lamp", "door"}) String name,
                @Named("state") @Suggest({"on", "off"}) String state,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @RootCommand("dim")
    public static final class DimCommand {

        @Execute
        public void dim(
                BukkitCommandSource source,
                @Named("switch") @Suggest({"lamp", "door"}) String name,
                @Flag("delay") @Suggest("5") Integer delay,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @RootCommand("press")
    public static final class PressCommand {

        @Execute
        public void press(BukkitCommandSource source, @Named("switch") @Suggest("lamp") String name, @Switch("one") boolean one) {
        }
    }

    @RootCommand("play")
    public static final class PlayCommand {

        @Execute
        public void play(
                BukkitCommandSource source,
                @Named("song") @Suggest("cat") String song,
                @Switch("one") boolean one,
                @Switch("two") boolean two
        ) {
        }
    }

    /** The second {@code text} gets a number because of the first one. */
    @RootCommand("memo")
    public static final class MemoCommand {

        @Execute
        public void number(BukkitCommandSource source, @Named("text") @Suggest("7") Integer number) {
        }

        @Execute
        public void text(BukkitCommandSource source, @Greedy @Named("text") @Suggest("milk") String text) {
        }
    }

    /** {@code text} gets a number because {@code world} asks. */
    @RootCommand("shout")
    public static final class ShoutCommand {

        @Execute
        public void world(BukkitCommandSource source, @Named("world") World world, @Named("times") Integer times) {
        }

        @Execute
        public void text(BukkitCommandSource source, @Greedy @Named("text") @Suggest("hello") String text) {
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

    /** How the server sends a tree depends on its version. */
    private enum Paper {
        BEFORE_26_4, SINCE_26_4;

        AskingClient client(PlayerMock player, RootCommandNode<PlayerMock> tree) {
            return this == SINCE_26_4 ? AskingClient.since26_4(player, tree) : AskingClient.of(player, tree);
        }
    }

    private RootCommandNode<PlayerMock> tree(String command) {
        return new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, command).root();
    }

    /** The server sends all commands together, and before Minecraft 26.4 it joins equal nodes of different ones. */
    private RootCommandNode<PlayerMock> tree(List<String> commands) {
        var root = new RootCommandNode<PlayerMock>();
        commands.forEach(command -> tree(command).getChildren().forEach(root::addChild));
        return root;
    }

    private RootCommandNode<PlayerMock> detailedTree(String command, boolean overloadsLeadOnTogether) {
        var root = new RootCommandNode<PlayerMock>();
        root.addChild(DetailedTrees.detailedTree(
                new ModernPaperBrigadierManager<>(imperat), Objects.requireNonNull(imperat.getCommand(command)), overloadsLeadOnTogether));
        return root;
    }

    private List<AskingClient> clients(PlayerMock player, String command) {
        return Arrays.stream(Paper.values()).map(paper -> paper.client(player, tree(command))).toList();
    }

    private List<AskingClient> clientsOfPlayers(Paper paper, RootCommandNode<PlayerMock> tree) {
        return players.stream().map(player -> paper.client(player, tree)).toList();
    }

    private void showsWhatTheServerAnswers(String command, int words, String... vocabulary) {
        showsWhatTheServerAnswers(Set.of(), command, words, vocabulary);
    }

    /** @param completedByClient what the client adds by itself, maybe also where it does not fit */
    private void showsWhatTheServerAnswers(Set<String> completedByClient, String command, int words, String... vocabulary) {
        for (Paper paper : Paper.values()) {
            showsWhatTheServerAnswers(paper, completedByClient, command, lines(command + " ", words, vocabulary));
        }
    }

    private void showsWhatTheServerAnswers(Paper paper, Set<String> completedByClient, String command, List<String> lines) {
        showsWhatTheServerAnswers(paper, clientsOfPlayers(paper, tree(command)), completedByClient, command, lines);
    }

    /** @param clients those of {@link #players}. They have {@code command}, and maybe others. */
    private void showsWhatTheServerAnswers(
            Paper paper, List<AskingClient> clients, Set<String> completedByClient, String command, List<String> lines
    ) {
        var detailedTree = detailedTree(command, true);
        var separateOverloads = detailedTree(command, false);
        for (AskingClient client : clients) {
            PlayerMock player = players.get(clients.indexOf(client));
            var ideal = AskingClient.withRoomForAll(player, detailedTree);
            var separate = AskingClient.withRoomForAll(player, separateOverloads);
            assertEquals(List.of(), client.positionsWithSeveralQuestions(), command);
            for (String line : lines) {
                String situation = paper + " " + player.getName() + " '" + line + "'";
                assertEquals(ideal.answerOfServer(line), client.answerOfServer(line), situation);

                var window = client.complete(line);
                var expected = ideal.complete(line).completions();
                assertNotNull(window.completions(), situation);
                assertEquals(expected, window.completions().stream()
                                               .filter(shown -> expected.contains(shown) || !completedByClient.contains(shown))
                                               .toList(), situation);
                assertTrue(window.completions().containsAll(separate.complete(line).completions()), situation);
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
        registerNativeTypes();
        imperat.registerCommand(new NativeTypesCommand());
        showsWhatTheServerAnswers(
                Set.of("adventure", "creative", "spectator", "survival"),
                "give", 3, "creative", "minecraft:overworld", "anna", "-silent", "all", "1"
        );
    }

    private void registerNativeTypes() {
        imperat.config().registerArgType(GameMode.class, PaperBukkitArgumentType.of(GameMode.class, PaperArgumentTypes.gameMode()));
        imperat.config().registerArgType(World.class, PaperBukkitArgumentType.of(World.class, PaperArgumentTypes.world()));
    }

    @Test
    void everyProviderIsAskedOnceAndMayFail() {
        List<Throwable> handled = new ArrayList<>();
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> handled.add(error));
        imperat.registerCommand(new FaultyCommand());
        for (AskingClient client : clients(players.get(0), "faulty")) {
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

    /** Before Minecraft 26.4, two nodes are the same to the server whether they ask or not, and it only sends one of them. */
    @Test
    void theSameArgumentOfAnotherCommand() {
        imperat.registerCommand(new SoloCommand());
        imperat.registerCommand(new DuoCommand());
        for (List<String> order : List.of(List.of("solo", "duo"), List.of("duo", "solo"))) {
            for (Paper paper : Paper.values()) {
                AskingClient client = paper.client(players.get(0), tree(order));
                assertEquals(List.of("anna"), client.complete("solo ").completions());
                assertEquals(List.of("5", "anna"), client.complete("duo ").completions());
            }
        }
    }

    /** Both have a second {@code text}, for different reasons, and only one of them asks. */
    @Test
    void aNumberedArgumentOfAnotherCommand() {
        registerNativeTypes();
        imperat.registerCommand(new MemoCommand());
        imperat.registerCommand(new ShoutCommand());
        for (List<String> order : List.of(List.of("memo", "shout"), List.of("shout", "memo"))) {
            for (Paper paper : Paper.values()) {
                var clients = clientsOfPlayers(paper, tree(order));
                showsWhatTheServerAnswers(paper, clients, Set.of(), "memo", lines("memo ", 2, "7", "milk"));
                showsWhatTheServerAnswers(
                        paper, clients, Set.of("minecraft:overworld"), "shout", lines("shout ", 2, "hello", "minecraft:overworld", "1"));
            }
        }
    }

    /** The node for switches does not ask either, so it must not be the same as an argument that does. */
    @Test
    void anArgumentNamedLikeTheNodeForSwitches() {
        imperat.registerCommand(new ToggleCommand());
        imperat.registerCommand(new DimCommand());
        showsWhatTheServerAnswers("toggle", 3, "lamp", "on", "-silent");
        showsWhatTheServerAnswers("dim", 4, "lamp", "-delay", "5", "-silent");
    }

    @Test
    void anArgumentOfAnotherCommandNamedLikeTheNodeForSwitches() {
        imperat.registerCommand(new PressCommand());
        imperat.registerCommand(new PlayCommand());
        for (List<String> order : List.of(List.of("press", "play"), List.of("play", "press"))) {
            for (Paper paper : Paper.values()) {
                var clients = clientsOfPlayers(paper, tree(order));
                showsWhatTheServerAnswers(paper, clients, Set.of(), "press", lines("press ", 2, "lamp", "-one"));
                showsWhatTheServerAnswers(paper, clients, Set.of(), "play", lines("play ", 3, "cat", "-one", "-two"));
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

    /** The client has to read a quoted value too, or it does not ask for anything behind it. */
    @Test
    void quotedValuesOfAnOverload() {
        imperat.registerCommand(new MailCommand());
        showsWhatTheServerAnswers("mail", 4, "7", "vips", "\"my vips\"", "\"big news\"");

        for (AskingClient client : clients(players.get(0), "mail")) {
            assertEquals(List.of("now"), client.complete("mail \"my vips\" news n").completions());
            assertEquals(List.of("later"), client.complete("mail \"my vips\" \"big news\" la").completions());
        }
    }

    @Test
    void quotedValuesOfAnArgumentThatDoesNotAsk() {
        imperat.registerCommand(new TeamCommand());
        showsWhatTheServerAnswers("team", 3, "1", "red", "\"blue team\"", "member");

        for (AskingClient client : clients(players.get(2), "team")) {
            assertEquals(List.of("member"), client.complete("team \"blue team\" m").completions());
        }
    }

    @Test
    void quotedValuesOfAnArgumentThatIsAlsoANumber() {
        imperat.registerCommand(new FindCommand());
        for (AskingClient client : clients(players.get(0), "find")) {
            assertEquals(List.of("7", "9", "anna"), client.complete("find ").completions());
            assertEquals(List.of("now"), client.complete("find \"my name\" nether n").completions());
        }
    }

    /** Brigadier leaves out a node that throws this, and shows what the others have. */
    @Test
    void aNodeMayRefuseToSuggestAnything() {
        imperat.registerCommand(new PayCommand());
        var manager = new BaseBrigadierManager<>(imperat) {

            @Override
            public BukkitCommandSource wrapCommandSource(Object source) {
                return imperat.wrapSender(source);
            }

            @Override
            public ArgumentType<?> getArgumentType(Argument<BukkitCommandSource> parameter) {
                return getStringArgType(parameter);
            }

            @Override
            protected <BS> com.mojang.brigadier.suggestion.SuggestionProvider<BS> createSuggestionProvider(
                    Command<BukkitCommandSource> command, Argument<BukkitCommandSource> parameter
            ) {
                if (parameter.getName().equals("amount")) {
                    return (context, builder) -> {
                        throw CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownArgument().create();
                    };
                }
                return super.createSuggestionProvider(command, parameter);
            }
        };
        var client = AskingClient.of(players.get(0), new BrigadierHarness(manager, imperat, "pay").root());

        assertEquals(List.of("red"), client.complete("pay ").completions());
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

        assertEquals(Set.of("price", "who", "who_2"), namesAfter("case"));
    }

    /** The client follows the first argument that takes the word, so that one has to lead on for the others too. */
    @Test
    void overloadsOfDifferentLength() {
        imperat.registerCommand(new GiveCommand());
        for (AskingClient client : clients(players.get(0), "give")) {
            assertEquals(List.of("-silent", "64"), client.complete("give apple ").completions());
            assertEquals(List.of("64"), client.complete("give apple 6").completions());
            assertEquals(List.of("64", "fast"), client.complete("give speed apple ").completions());
            assertEquals(List.of("fun"), client.complete("give speed apple 64 ").completions());
            assertEquals(List.of("minecraft:gold"), client.complete("give item apple minecraft:g").completions());
            assertEquals(List.of("minecraft:gold"), client.complete("give item apple 1 minecraft:g").completions());
            assertEquals(List.of("64"), client.complete("give player Steve ").completions());
        }
    }

    /** What follows an argument is not for a player who may not use it, even if another argument leads there too. */
    @Test
    void overloadsOfDifferentLengthForDifferentPlayers() {
        imperat.registerCommand(new TeamCommand());

        for (PlayerMock player : players) {
            List<String> roles = player.hasPermission("argument") ? List.of("member") : List.of();
            for (AskingClient client : clients(player, "team")) {
                assertEquals(roles, client.complete("team red ").completions(), player.getName());
                assertEquals(roles, client.answerOfServer("team red "), player.getName());
            }
        }
    }

    /** Servers send a node once for every way to it, so there must not be more ways with every argument. */
    @Test
    void overloadsDoNotMultiplyTheTree() {
        var command = Command.create(imperat, "long");
        command.pathway(pathwayOf(IntStream.range(0, 6).mapToObj(i -> Argument.<BukkitCommandSource>requiredText("text" + i)).toList()));
        command.pathway(pathwayOf(IntStream.range(0, 6).mapToObj(i -> Argument.<BukkitCommandSource>requiredInt("number" + i)).toList()));
        imperat.registerSimpleCommand(command.build());

        // Two arguments at each position, and what stands behind the one that leads nowhere.
        assertEquals(1 + 5 * 3 + 2, waysThrough(tree("long").getChild("long")));
    }

    private static CommandPathway.Builder<BukkitCommandSource> pathwayOf(List<? extends ArgumentBuilder<BukkitCommandSource, ?>> arguments) {
        return CommandPathway.<BukkitCommandSource>builder().argBuilders(List.copyOf(arguments)).execute((source, context) -> {
        });
    }

    private static int waysThrough(CommandNode<?> node) {
        return 1 + node.getChildren().stream().mapToInt(BukkitBrigadierSingleQuestionTest::waysThrough).sum();
    }

    /** Commands of all shapes, in which everything may need a permission. */
    @Test
    void anyCommand() {
        List<String> built = new ArrayList<>();
        for (int seed = 0; seed < 200; seed++) {
            Command<BukkitCommandSource> command = anyCommand("any" + seed, new Random(seed));
            try {
                imperat.registerSimpleCommand(command);
            } catch (AmbiguousCommandException ignored) {
                continue;
            }
            built.add(command.getName());
            showsWhatTheServerAnswers(command.getName(), 2, "word", "1", "-one", "-two", "sub");
            showsWhatTheServerAnswers(command.getName(), 2, "\"a b\"", "word");
            showsWhatTheServerAnswers(command.getName(), 2, "a:b", "word");
        }
        assertTrue(built.size() > 100, "only " + built.size() + " of the commands are possible");

        for (Paper paper : Paper.values()) {
            var clients = clientsOfPlayers(paper, tree(built));
            for (String command : built) {
                showsWhatTheServerAnswers(paper, clients, Set.of(), command, lines(command + " ", 2, "word", "\"a b\"", "-one", "-two"));
            }
        }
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
        // Some of them are called like the nodes for flags.
        List<String> names = new ArrayList<>(List.of("a", "b", "c", "switch", "flag", "flag_2"));
        Collections.shuffle(names, random);
        for (int index = 0; index < count; index++) {
            boolean optional = index >= required;
            String name = names.get(index);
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
