package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import org.bukkit.GameMode;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BrigadierTypeFactory;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.responses.ResponseKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;

/** The Brigadier types that a plugin chooses with {@code brigadierType}. */
class BrigadierTypeRegistryTest {

    record Percent(int value) {
    }

    record Discount(Percent percent) {
    }

    record Coupon(Discount discount) {
    }

    record Corner(int x, int y, int z) {
    }

    record Area(String text) {
    }

    record Arena(String name) {
    }

    record Place(String text) {
    }

    /** Accepts more than the client does, so that it shows who judges a value. */
    private static class PercentType extends SimpleArgumentType<BukkitCommandSource, Percent> {

        PercentType() {
            addStaticSuggestions("25", "50");
        }

        @Override
        public Percent parse(
                studio.mevera.imperat.context.@NotNull CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull String input
        ) throws CommandException {
            try {
                return new Percent(Integer.parseInt(input));
            } catch (NumberFormatException e) {
                throw new ArgumentParseException(ResponseKey.UNKNOWN_VALUE, input).withPlaceholder("value_type", "Percent");
            }
        }
    }

    private static final class CornerType extends SimpleArgumentType<BukkitCommandSource, Corner> {

        CornerType() {
            super(3);
            addStaticSuggestions("0", "64");
        }

        @Override
        public Corner parse(
                studio.mevera.imperat.context.@NotNull CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull String input
        ) throws CommandException {
            String[] parts = input.split(" ");
            try {
                return new Corner(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            } catch (NumberFormatException e) {
                throw new ArgumentParseException(ResponseKey.UNKNOWN_VALUE, input).withPlaceholder("value_type", "Corner");
            }
        }
    }

    /** Does not tell how many words it reads, which is the default of Imperat's argument types. */
    private static final class AreaType extends studio.mevera.imperat.command.arguments.type.ArgumentType<BukkitCommandSource, Area> {

        @Override
        public Area parse(
                studio.mevera.imperat.context.@NotNull CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull Cursor<BukkitCommandSource> cursor
        ) throws CommandException {
            return new Area(cursor.peek().equals("here") ? cursor.next() : cursor.collect(3));
        }
    }

    /** Reads one word, but does not say so: it may read as many as it likes. */
    private static final class ArenaType extends studio.mevera.imperat.command.arguments.type.ArgumentType<BukkitCommandSource, Arena> {

        @Override
        public Arena parse(
                studio.mevera.imperat.context.@NotNull CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull Cursor<BukkitCommandSource> cursor
        ) throws CommandException {
            return new Arena(cursor.next());
        }
    }

    /** Reads {@code here} or three words, and says so. */
    private static final class PlaceType extends studio.mevera.imperat.command.arguments.type.ArgumentType<BukkitCommandSource, Place> {

        PlaceType() {
            addStaticSuggestions("0", "here");
        }

        @Override
        public Place parse(
                studio.mevera.imperat.context.@NotNull CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull Cursor<BukkitCommandSource> cursor
        ) throws CommandException {
            return new Place(cursor.peek().equals("here") ? cursor.next() : cursor.collect(3));
        }

        @Override
        public @NotNull SortedSet<Integer> getTokenCounts(
                @NotNull Argument<BukkitCommandSource> argument, @NotNull ImperatConfig<BukkitCommandSource> config
        ) {
            return new TreeSet<>(List.of(1, 3));
        }
    }

    /** What a plugin has for its own values on Paper. Only its native type reaches the client. */
    private static final class PaperPercent implements CustomArgumentType<Percent, Integer> {

        @Override
        public Percent parse(StringReader reader) {
            throw new UnsupportedOperationException("Imperat reads the value");
        }

        @Override
        public ArgumentType<Integer> getNativeType() {
            return IntegerArgumentType.integer(0, 100);
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            return builder.suggest("99").buildFuture();
        }
    }

    private static final class UnknownType implements ArgumentType<String> {

        @Override
        public String parse(StringReader reader) {
            return reader.readUnquotedString();
        }
    }

    private static final List<Object> RECEIVED = new ArrayList<>();

    @RootCommand("shop")
    public static final class ShopCommand {

        @SubCommand("percent")
        public void percent(BukkitCommandSource source, @Named("percent") Percent percent, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(percent);
            RECEIVED.add(item);
        }

        @SubCommand("optional")
        public void optional(BukkitCommandSource source, @Named("percent") Optional<Percent> percent) {
            RECEIVED.add(percent);
        }

        @SubCommand("omitted")
        public void omitted(
                BukkitCommandSource source, @Named("percent") @studio.mevera.imperat.annotations.types.Optional Percent percent,
                @Named("item") @studio.mevera.imperat.annotations.types.Optional @Suggest("apple") String item
        ) {
            RECEIVED.add(percent);
            RECEIVED.add(item);
        }

        @SubCommand("future")
        public void future(BukkitCommandSource source, @Named("percent") CompletableFuture<Percent> percent) {
            RECEIVED.add(percent.join());
        }

        @SubCommand("discount")
        public void discount(BukkitCommandSource source, @Named("percent") Discount discount) {
            RECEIVED.add(discount);
        }

        @SubCommand("coupon")
        public void coupon(BukkitCommandSource source, @Named("percent") Coupon coupon) {
            RECEIVED.add(coupon);
        }

        @SubCommand("either")
        public void either(BukkitCommandSource source, @Named("percent") Either<Percent, String> either) {
            RECEIVED.add(either);
        }

        @SubCommand("amount")
        public void amount(BukkitCommandSource source, @Named("amount") int amount) {
            RECEIVED.add(amount);
        }

        @SubCommand("mode")
        public void mode(BukkitCommandSource source, @Named("mode") GameMode mode) {
            RECEIVED.add(mode);
        }

        @SubCommand("note")
        public void note(BukkitCommandSource source, @Named("text") @Greedy String text) {
            RECEIVED.add(text);
        }

        @SubCommand("name")
        public void name(BukkitCommandSource source, @Named("name") String name) {
            RECEIVED.add(name);
        }

        @SubCommand("suggested")
        public void suggested(BukkitCommandSource source, @Named("percent") @Suggest("75") Percent percent) {
            RECEIVED.add(percent);
        }

        @SubCommand("corner")
        public void corner(BukkitCommandSource source, @Named("corner") Corner corner, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(corner);
            RECEIVED.add(item);
        }

        @SubCommand("area")
        public void area(BukkitCommandSource source, @Named("area") Area area, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(area);
            RECEIVED.add(item);
        }
    }

    @RootCommand("sell")
    public static final class SellCommand {

        @SubCommand("one")
        public void one(
                BukkitCommandSource source, @Named("percent") Percent percent, @Switch("silent") boolean silent,
                @Flag("tax") Percent tax
        ) {
            RECEIVED.add(percent);
            RECEIVED.add(silent);
            RECEIVED.add(tax);
        }

        @SubCommand("at")
        public void at(BukkitCommandSource source, @Named("corner") Corner corner, @Switch("silent") boolean silent) {
            RECEIVED.add(corner);
            RECEIVED.add(silent);
        }
    }

    @RootCommand("raise")
    public static final class RaiseCommand {

        @Execute
        public void amount(BukkitCommandSource source, @Named("percent") Percent percent, @Named("amount") int amount) {
            RECEIVED.add(percent);
            RECEIVED.add(amount);
        }

        @Execute
        public void item(
                BukkitCommandSource source, @Named("percent") String percent, @Named("item") GameMode item, @Named("when") GameMode when
        ) {
            RECEIVED.add(percent);
            RECEIVED.add(item);
            RECEIVED.add(when);
        }
    }

    /** Overloads of different length, whose first arguments have different names. */
    @RootCommand("buy")
    public static final class BuyCommand {

        @Execute
        public void percent(BukkitCommandSource source, @Named("percent") double percent, @Named("item") @Suggest("apple") String item) {
        }

        @Execute
        public void mode(
                BukkitCommandSource source, @Named("mode") GameMode mode, @Named("amount") @Suggest("64") int amount,
                @Named("when") @Suggest("now") String when
        ) {
        }

        @Execute
        public void name(
                BukkitCommandSource source, @Named("name") String name, @Named("amount") @Suggest("64") int amount,
                @Named("when") @Suggest("now") String when
        ) {
        }
    }

    /** Usages that only differ in their last argument. */
    @RootCommand("go")
    public static final class GoCommand {

        @Execute
        public void corner(BukkitCommandSource source, @Named("corner") Corner corner) {
            RECEIVED.add(corner);
        }

        @Execute
        public void name(BukkitCommandSource source, @Named("name") @Suggest("Steve") String name) {
            RECEIVED.add(name);
        }

        @SubCommand("optional")
        public void optional(
                BukkitCommandSource source, @Named("corner") @studio.mevera.imperat.annotations.types.Optional Corner corner,
                @Named("item") @studio.mevera.imperat.annotations.types.Optional @Suggest("apple") String item
        ) {
            RECEIVED.add(corner);
        }
    }

    /** The arguments of these usages only get beside each other because their first ones take the same words. */
    @RootCommand("build")
    public static final class BuildCommand {

        @Execute
        public void corner(
                BukkitCommandSource source, @Named("a") int a, @Named("corner") Corner corner, @Named("item") @Suggest("apple") String item
        ) {
            RECEIVED.add(corner);
        }

        @Execute
        public void name(
                BukkitCommandSource source, @Named("b") String b, @Named("name") @Suggest("Steve") String name,
                @Named("amount") @Suggest("7") int amount, @Named("when") @Suggest("now") String when
        ) {
            RECEIVED.add(name);
        }
    }

    /** As {@link BuildCommand}, for subcommands that are declared twice. The second corner is only beside words of the first. */
    @RootCommand("fill")
    public static final class FillCommand {

        @SubCommand("x")
        public void corners(
                BukkitCommandSource source, @Named("from") Corner from, @Named("to") Corner to, @Named("item") @Suggest("apple") String item
        ) {
            RECEIVED.add(from);
            RECEIVED.add(to);
        }

        @SubCommand("x")
        public void name(
                BukkitCommandSource source, @Named("name") @Suggest("Steve") String name, @Named("amount") @Suggest("7") int amount,
                @Named("when") @Suggest("now") String when, @Named("where") @Suggest("there") String where,
                @Named("why") @Suggest("fun") String why
        ) {
            RECEIVED.add(name);
        }

        @SubCommand("alone")
        public void alone(BukkitCommandSource source, @Named("corner") Corner corner, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(corner);
        }
    }

    /** The second word of the first usage's corner is beside the other corner. */
    @RootCommand("send")
    public static final class SendCommand {

        @Execute
        public void name(BukkitCommandSource source, @Named("name") String name, @Named("corner") Corner corner) {
        }

        @Execute
        public void mode(
                BukkitCommandSource source, @Named("mode") GameMode mode, @Named("item") @Suggest("apple") String item, @Named("to") Corner to
        ) {
        }
    }

    /** The first usage takes a part of what the second one does. */
    @RootCommand("move")
    public static final class MoveCommand {

        @Execute
        public void mode(BukkitCommandSource source, @Named("mode") GameMode mode, @Named("corner") Corner corner) {
        }

        @Execute
        public void name(BukkitCommandSource source, @Named("name") String name, @Named("from") Corner from, @Named("to") Corner to) {
        }
    }

    @RootCommand("visit")
    public static final class VisitCommand {

        @Execute
        public void arena(BukkitCommandSource source, @Named("arena") Arena arena, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(arena);
            RECEIVED.add(item);
        }

        @Execute
        public void name(
                BukkitCommandSource source, @Named("name") String name, @Named("amount") @Suggest("7") int amount,
                @Named("when") @Suggest("now") String when
        ) {
            RECEIVED.add(name);
            RECEIVED.add(amount);
        }
    }

    @RootCommand("play")
    public static final class PlayCommand {

        @SubCommand("join")
        public void join(
                BukkitCommandSource source, @Named("arena") Arena arena, @Named("item") @Suggest("apple") String item,
                @Switch("silent") boolean silent
        ) {
            RECEIVED.add(arena);
            RECEIVED.add(item);
        }

        @SubCommand("watch")
        public void watch(BukkitCommandSource source, @Named("arena") Arena arena, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(arena);
            RECEIVED.add(item);
        }

        @SubCommand("watch")
        public void watch(
                BukkitCommandSource source, @Named("name") String name, @Named("amount") @Suggest("7") int amount,
                @Named("when") @Suggest("now") String when
        ) {
            RECEIVED.add(name);
            RECEIVED.add(amount);
        }

        @SubCommand("at")
        public void at(BukkitCommandSource source, @Named("place") Place place, @Named("item") @Suggest("apple") String item) {
            RECEIVED.add(place);
            RECEIVED.add(item);
        }
    }

    @RootCommand("broken")
    public static final class BrokenCommand {

        @SubCommand("sub")
        public void run(BukkitCommandSource source, @Named("item") String item, @Named("percent") Percent percent) {
        }
    }

    private PaperServerMock server;
    private PlayerMock player;
    private BukkitImperat<BukkitCommandSource> imperat;

    @BeforeEach
    void setUp() {
        RECEIVED.clear();
        server = MockBukkit.mock(new PaperServerMock(new PaperServerMock.ReopenableRegistrar()));
        LifecycleEventRunnerMock.INSTANCE.reset();
        PaperCommandsMock.INSTANCE.newDispatcher();
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    /** Paper only lets a plugin use Brigadier if Imperat is built in {@code onEnable}. */
    public static class TypePlugin extends JavaPlugin {

        private static UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings;
        private BukkitImperat<BukkitCommandSource> imperat;

        @Override
        public void onEnable() {
            imperat = create(this, settings);
        }
    }

    private static BukkitImperat<BukkitCommandSource> create(
            Plugin plugin, UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings
    ) {
        var percent = new PercentType();
        var discount = percent.map(Discount.class, Discount::new);
        return settings.apply(BukkitImperat.builder(plugin)
                                      .argType(Percent.class, percent)
                                      .argType(Discount.class, discount)
                                      .argType(Coupon.class, discount.map(Coupon.class, Coupon::new))
                                      .argType(Corner.class, new CornerType())
                                      .argType(Area.class, new AreaType())
                                      .argType(Arena.class, new ArenaType())
                                      .argType(Place.class, new PlaceType())).build();
    }

    private BrigadierHarness tree(Object command, String name, UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings) {
        imperat = create(MockBukkit.createMockPlugin(), settings);
        imperat.registerCommand(command);
        return new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, name);
    }

    private BrigadierHarness shop(UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings) {
        return tree(new ShopCommand(), "shop", settings);
    }

    private static UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> percentIsNumber() {
        return builder -> builder.brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100));
    }

    private static UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> cornerIsPosition() {
        return builder -> builder.brigadierType(Corner.class, argument -> ArgumentTypes.blockPosition());
    }

    private static ArgumentType<?> clientType(BrigadierHarness tree, String... path) {
        CommandNode<PlayerMock> node = tree.command();
        for (String name : path) {
            node = node.getChild(name);
            assertNotNull(node, name);
        }
        return BrigadierHarness.clientType(((ArgumentCommandNode<PlayerMock, ?>) node).getType());
    }

    private static boolean hasPosition(CommandNode<PlayerMock> node) {
        return (node instanceof ArgumentCommandNode<PlayerMock, ?> argument
                        && ArgumentTypes.blockPosition().getClass().isInstance(BrigadierHarness.clientType(argument.getType())))
                       || node.getChildren().stream().anyMatch(BrigadierTypeRegistryTest::hasPosition);
    }

    private List<Object> run(BrigadierHarness tree, String line) {
        RECEIVED.clear();
        tree.run(player, line);
        return List.copyOf(RECEIVED);
    }

    // ---------------------------------------------------------------- which type an argument gets

    @Test
    void withoutARegisteredTypeTheClientGetsText() {
        assertEquals(StringArgumentType.StringType.QUOTABLE_PHRASE,
                assertInstanceOf(StringArgumentType.class, clientType(shop(builder -> builder), "percent", "percent")).getType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"percent", "optional", "omitted", "future", "discount", "coupon", "suggested"})
    void theTypeIsUsedForTheValueAndWhateverIsMadeOfIt(String subcommand) {
        assertEquals(IntegerArgumentType.integer(0, 100), clientType(shop(percentIsNumber()), subcommand, "percent"));
    }

    @Test
    void aTypeInTheMiddleOfTheChainIsFound() {
        var tree = shop(builder -> percentIsNumber().apply(builder)
                                           .brigadierType(Discount.class, argument -> IntegerArgumentType.integer(0, 50)));

        assertEquals(IntegerArgumentType.integer(0, 100), clientType(tree, "percent", "percent"));
        assertEquals(IntegerArgumentType.integer(0, 50), clientType(tree, "discount", "percent"));
        assertEquals(IntegerArgumentType.integer(0, 50), clientType(tree, "coupon", "percent"));
    }

    /** It may be the other alternative, which the type would refuse. */
    @Test
    void anEitherStaysText() {
        var tree = shop(percentIsNumber());

        assertInstanceOf(StringArgumentType.class, clientType(tree, "either", "percent"));
        assertTrue(tree.asClient().accepts(player, "shop either none"));
    }

    @Test
    void theTypeCanBeRegisteredForTheClassOfTheArgumentType() {
        for (Class<?> type : List.of(PercentType.class, SimpleArgumentType.class)) {
            var tree = shop(builder -> builder.brigadierType(type, argument -> DoubleArgumentType.doubleArg())
                                               .brigadierType(Percent.class, argument -> BoolArgumentType.bool()));
            assertEquals(DoubleArgumentType.doubleArg(), clientType(tree, "percent", "percent"));
        }
    }

    @Test
    void primitivesAndTheirWrappersAreTheSame() {
        for (Class<?> type : List.of(int.class, Integer.class)) {
            assertEquals(IntegerArgumentType.integer(1),
                    clientType(shop(builder -> builder.brigadierType(type, argument -> IntegerArgumentType.integer(1))), "amount", "amount"));
        }
    }

    @Test
    void theTypeComesBeforeTheOneThatImperatHas() {
        assertFalse(clientType(shop(builder -> builder), "mode", "mode") instanceof StringArgumentType);

        var tree = shop(builder -> builder.brigadierType(GameMode.class, argument -> StringArgumentType.word()));

        assertEquals(StringArgumentType.StringType.SINGLE_WORD,
                assertInstanceOf(StringArgumentType.class, clientType(tree, "mode", "mode")).getType());
        assertEquals(List.of("survival", "spectator"), tree.suggest(player, "shop mode s").stream().sorted((a, b) -> b.compareTo(a)).toList(),
                "the suggestions stay those of the built-in type");
        assertEquals(List.of(GameMode.CREATIVE), run(tree, "shop mode creative"));
    }

    @Test
    void theLastRegistrationCounts() {
        var tree = shop(builder -> builder.brigadierType(Percent.class, argument -> BoolArgumentType.bool())
                                           .brigadierType(Percent.class, argument -> IntegerArgumentType.integer(3)));

        assertEquals(IntegerArgumentType.integer(3), clientType(tree, "percent", "percent"));
    }

    @Test
    void theFactoryKnowsTheArgument() {
        var tree = shop(builder -> builder.brigadierType(String.class, argument ->
                argument.getName().equals("name") ? StringArgumentType.word() : BoolArgumentType.bool()));

        assertEquals(StringArgumentType.StringType.SINGLE_WORD, ((StringArgumentType) clientType(tree, "name", "name")).getType());
        assertInstanceOf(BoolArgumentType.class, clientType(tree, "percent", "percent", "item"));
    }

    @Test
    void greedyTextStaysGreedyText() {
        var tree = shop(builder -> builder.brigadierType(String.class, argument -> StringArgumentType.word()));

        assertEquals(StringArgumentType.StringType.GREEDY_PHRASE, ((StringArgumentType) clientType(tree, "note", "text")).getType());
        assertEquals(List.of("what: a day!"), run(tree, "shop note what: a day!"));
    }

    // ---------------------------------------------------------------- Imperat judges the value

    @Test
    void theClientRefusesWhatImperatMayStillAccept() {
        var tree = shop(percentIsNumber());

        assertTrue(tree.asClient().accepts(player, "shop percent 50 apple"));
        assertFalse(tree.asClient().accepts(player, "shop percent 500 apple"));
        assertEquals(List.of(new Percent(500), "apple"), run(tree, "shop percent 500 apple"));
    }

    @Test
    void imperatAnswersForAWrongValue() {
        assertEquals(List.of(), run(shop(percentIsNumber()), "shop percent half apple"));
        assertTrue(player.nextMessage().contains("'half'"));
    }

    @Test
    void completionsGoOnBehindAValueThatTheClientRefuses() {
        var tree = shop(percentIsNumber());

        assertEquals(List.of("apple"), tree.suggest(player, "shop percent 500 "));
        assertEquals(List.of("apple"), AskingClient.of(player, tree.root()).complete("shop percent 50 a").completions());
        assertEquals(List.of("apple"), AskingClient.of(player, tree.root()).complete("shop percent 500 a").completions());
    }

    @Test
    void onlyTheNativeTypeOfACustomTypeIsUsed() {
        var tree = shop(builder -> builder.brigadierType(Percent.class, argument -> new PaperPercent()));

        assertEquals(IntegerArgumentType.integer(0, 100), clientType(tree, "percent", "percent"));
        assertEquals(List.of(new Percent(7), "apple"), run(tree, "shop percent 7 apple"));
    }

    // ---------------------------------------------------------------- suggestions

    @Test
    void imperatSuggestsTheValues() {
        var tree = shop(builder -> builder.brigadierType(Percent.class, argument -> new PaperPercent()));

        for (String subcommand : List.of("percent", "optional", "future", "discount", "coupon")) {
            assertEquals(List.of("25", "50"), tree.suggest(player, "shop " + subcommand + " "), subcommand);
        }
    }

    @Test
    void theBrigadierTypeSuggestsTheValuesIfThePluginWantsThat() {
        var tree = shop(builder -> builder.brigadierType(
                Percent.class, BrigadierTypeFactory.withNativeSuggestions(argument -> new PaperPercent())));

        for (String subcommand : List.of("percent", "optional", "future", "discount", "coupon")) {
            assertEquals(List.of("99"), tree.suggest(player, "shop " + subcommand + " "), subcommand);
        }
        assertEquals(List.of("75"), tree.suggest(player, "shop suggested "), "those of the argument come first");
        assertEquals(List.of("apple"), tree.suggest(player, "shop percent 9 "));
    }

    @Test
    void aMappedTypeKeepsItsOwnSuggestions() {
        imperat = BukkitImperat.builder(MockBukkit.createMockPlugin())
                          .argType(Discount.class, new PercentType().map(Discount.class, Discount::new)
                                                           .withSuggestions((context, argument) -> List.of("10")))
                          .brigadierType(Percent.class, BrigadierTypeFactory.withNativeSuggestions(argument -> new PaperPercent()))
                          .build();
        imperat.registerCommand(new DiscountCommand());
        var tree = new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, "discount");

        assertEquals(IntegerArgumentType.integer(0, 100), clientType(tree, "of", "percent"));
        assertEquals(List.of("10"), tree.suggest(player, "discount of "));
    }

    // ---------------------------------------------------------------- values of several words

    @ParameterizedTest
    @CsvSource({
            "shop corner 1 2 3 apple, true",
            "shop corner 1 b 3 apple, false",
    })
    void aTypeOfMinecraftStandsForTheWholeValue(String line, boolean accepted) {
        var tree = shop(cornerIsPosition());

        assertEquals(List.of("item"), tree.command().getChild("corner").getChild("corner").getChildren().stream().map(CommandNode::getName).toList());
        assertEquals(accepted, tree.asClient().accepts(player, line));
        assertTrue(tree.accepts(player, line), "Imperat answers");
        assertEquals(accepted ? List.of(new Corner(1, 2, 3), "apple") : List.of(), run(tree, line));
    }

    @Test
    void anIncompleteValueReachesImperat() {
        var tree = shop(cornerIsPosition());

        assertEquals(List.of(), run(tree, "shop corner 1 2"));
        assertNotNull(player.nextMessage());
    }

    @Test
    void aValueOfSeveralWordsIsCompletedWordByWord() {
        var tree = shop(cornerIsPosition());

        for (String typed : List.of("", "1 ", "1 2 ")) {
            assertEquals(List.of("0", "64"), tree.suggest(player, "shop corner " + typed), typed);
            assertEquals(List.of("0", "64"), AskingClient.of(player, tree.root()).complete("shop corner " + typed).completions(), typed);
        }
        assertEquals(List.of("shop corner 1 64"), tree.linesAfterSuggestion(player, "shop corner 1 6"));
        assertEquals(List.of("apple"), tree.suggest(player, "shop corner 1 2 3 "));
        assertEquals(List.of("apple"), tree.suggest(player, "shop corner 1 b 3 "));
    }

    @Test
    void theNativeSuggestionsReplaceTheWholeValue() {
        var tree = shop(builder -> builder.brigadierType(
                Corner.class, BrigadierTypeFactory.withNativeSuggestions(argument -> ArgumentTypes.blockPosition())));

        assertEquals(List.of("shop corner ~ ~ ~"), tree.linesAfterSuggestion(player, "shop corner "));
        assertEquals(List.of("shop corner ~ ~ ~"), tree.linesAfterSuggestion(player, "shop corner 1 "));
        assertEquals(List.of("apple"), tree.suggest(player, "shop corner 1 2 3 "));
    }

    @Test
    void aTypeOfBrigadierStandsForEachWord() {
        var tree = shop(builder -> builder.brigadierType(Corner.class, argument -> IntegerArgumentType.integer()));

        assertEquals(IntegerArgumentType.integer(), clientType(tree, "corner", "corner"));
        assertEquals(IntegerArgumentType.integer(), clientType(tree, "corner", "corner", "corner_part2", "corner_part3"));
        assertTrue(tree.asClient().accepts(player, "shop corner 1 2 3 apple"));
        assertFalse(tree.asClient().accepts(player, "shop corner 1 b 3 apple"));
        assertEquals(List.of(new Corner(1, 2, 3), "apple"), run(tree, "shop corner 1 2 3 apple"));
        assertEquals(List.of("0", "64"), tree.suggest(player, "shop corner 1 "));
    }

    /** Only the client's type knows where such a value ends, unless it refuses the value. */
    @ParameterizedTest
    @ValueSource(strings = {"1 2 3", "here"})
    void aValueOfUnknownLengthRuns(String value) {
        var tree = shop(builder -> builder.brigadierType(Area.class, argument -> ArgumentTypes.blockPosition()));

        assertEquals(List.of(new Area(value), "apple"), run(tree, "shop area " + value + " apple"));
        assertEquals(List.of("apple"), tree.suggest(player, "shop area 1 2 3 "));
    }

    // ---------------------------------------------------------------- flags

    private static List<UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>>> typesBesideFlags() {
        return List.of(
                percentIsNumber(),
                // These take a flag for a value.
                builder -> builder.brigadierType(Percent.class, argument -> StringArgumentType.word()),
                builder -> builder.brigadierType(Percent.class, argument -> ArgumentTypes.namespacedKey())
        );
    }

    @Test
    void theServerLeavesFlagsToTheirNodes() {
        for (var type : typesBesideFlags()) {
            var tree = tree(new SellCommand(), "sell", type);

            assertEquals("switch", tree.nodeConsuming(player, "sell one -silent 5", "-silent"));
            assertEquals("percent", tree.nodeConsuming(player, "sell one -silent 5", "5"));
            for (String line : List.of("sell one -silent -tax 7 5", "sell one 5 -silent -tax 7", "sell one -tax 7 5 -silent")) {
                assertEquals(List.of(new Percent(5), true, new Percent(7)), run(tree, line), line);
            }
        }
    }

    @Test
    void theClientKeepsCompletingBesideFlags() {
        for (var type : typesBesideFlags()) {
            var tree = tree(new SellCommand(), "sell", type);
            for (AskingClient client : List.of(AskingClient.of(player, tree.root()), AskingClient.since26_4(player, tree.root()))) {
                assertEquals(List.of("-silent", "-tax", "25", "50"), client.complete("sell one ").completions().stream().sorted().toList());
                assertEquals(List.of("-tax", "25", "50"), client.complete("sell one -silent ").completions().stream().sorted().toList());
                assertEquals(List.of("-silent", "-tax"), client.complete("sell one 5 ").completions().stream().sorted().toList());
                assertEquals(List.of("25", "50"), client.complete("sell one 5 -tax ").completions());
            }
        }
    }

    /** The client takes any word for a flag. */
    @Test
    void aWrongValueIsNotRedBesideFlags() {
        assertTrue(tree(new SellCommand(), "sell", percentIsNumber()).asClient().accepts(player, "sell one 500"));
    }

    @Test
    void aWholeValueLeavesFlagsToTheirNodes() {
        var tree = tree(new SellCommand(), "sell", cornerIsPosition());

        assertEquals(List.of(new Corner(1, 2, 3), true), run(tree, "sell at -silent 1 2 3"));
        assertEquals(List.of(new Corner(1, 2, 3), true), run(tree, "sell at 1 2 3 -silent"));
        assertTrue(tree.asClient().accepts(player, "sell at 1 2 3 -silent"));
        assertEquals(List.of("-silent"), tree.suggest(player, "sell at 1 2 3 "));
        for (AskingClient client : List.of(AskingClient.of(player, tree.root()), AskingClient.since26_4(player, tree.root()))) {
            assertEquals(List.of("-silent", "0", "64"), client.complete("sell at ").completions());
            assertTrue(client.complete("sell at 1 ").completions().containsAll(List.of("0", "64")));
            assertEquals(List.of("0", "64"), client.complete("sell at -silent 1 ").completions());
            assertEquals(List.of("-silent"), client.complete("sell at 1 2 3 ").completions());
        }
    }

    /** All flags of a command share the node for their values. */
    @Test
    void theValueOfAFlagStaysText() {
        var tree = tree(new SellCommand(), "sell", percentIsNumber());

        assertInstanceOf(StringArgumentType.class, clientType(tree, "one", "flag", "flag_value"));
        assertTrue(tree.asClient().accepts(player, "sell one 5 -tax 700"));
        assertEquals(List.of(new Percent(5), false, new Percent(700)), run(tree, "sell one 5 -tax 700"));
    }

    // ---------------------------------------------------------------- overloads

    @Test
    void overloadsWithTheSameTypeShareTheirNode() {
        List<BrigadierTypeFactory<BukkitCommandSource>> types = List.of(
                argument -> StringArgumentType.word(), argument -> StringArgumentType.string(), argument -> BoolArgumentType.bool(),
                argument -> IntegerArgumentType.integer(0, 100)
        );
        for (var type : types) {
            var tree = tree(new RaiseCommand(), "raise",
                    builder -> builder.brigadierType(Percent.class, type).brigadierType(String.class, type));

            assertEquals(List.of("percent"), tree.command().getChildren().stream().map(CommandNode::getName).toList());
            assertRaiseRuns(tree);
        }
    }

    @Test
    void overloadsWithOtherTypesHaveTheirOwnNode() {
        var tree = tree(new RaiseCommand(), "raise", percentIsNumber());

        assertEquals(2, tree.command().getChildren().size());
        assertTrue(tree.asClient().accepts(player, "raise five survival creative"));
        assertRaiseRuns(tree);
    }

    private static List<UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>>> typesOfOverloads() {
        return List.of(
                builder -> builder,
                builder -> builder.brigadierType(double.class, argument -> IntegerArgumentType.integer(0, 100)),
                builder -> builder.brigadierType(String.class, argument -> StringArgumentType.word()),
                builder -> builder.brigadierType(double.class, argument -> IntegerArgumentType.integer(0, 100))
                                   .brigadierType(String.class, argument -> StringArgumentType.word()),
                builder -> builder.brigadierType(double.class, argument -> IntegerArgumentType.integer(0, 100))
                                   .brigadierType(String.class, argument -> ArgumentTypes.namespacedKey()),
                builder -> builder.brigadierType(GameMode.class, argument -> StringArgumentType.word())
                                   .brigadierType(double.class, argument -> IntegerArgumentType.integer(0, 100))
        );
    }

    /** The server follows the first argument that takes the word, which every registered type does there. */
    @Test
    void completionsGoOnBehindEveryOverload() {
        for (int i = 0; i < typesOfOverloads().size(); i++) {
            var tree = tree(new BuyCommand(), "buy", typesOfOverloads().get(i));
            for (AskingClient client : List.of(AskingClient.of(player, tree.root()), AskingClient.since26_4(player, tree.root()))) {
                assertEquals(List.of(), client.positionsWithSeveralQuestions());
                for (String first : List.of("5", "five", "creative")) {
                    List<String> completions = client.complete("buy " + first + " ").completions();
                    assertTrue(completions.containsAll(List.of("apple", "64")), i + " " + first + " " + completions);
                }
                assertTrue(client.complete("buy five 64 ").completions().contains("now"), i + " five");
                assertTrue(client.complete("buy 5 64 ").completions().contains("now"), i + " 5");
            }
        }
    }

    @Test
    void aTypeOfMinecraftForOneWordIsUsedBesideAnotherArgument() {
        var tree = tree(new BuyCommand(), "buy", builder -> builder.brigadierType(String.class, argument -> ArgumentTypes.namespacedKey()));

        assertInstanceOf(ArgumentTypes.namespacedKey().getClass(), clientType(tree, "name"));
    }

    /** A server that follows one node for all words of a value cannot complete what the other usage has there. */
    @Test
    void aValueOfSeveralWordsStaysTextBesideAnotherArgument() {
        var tree = tree(new GoCommand(), "go", cornerIsPosition());

        assertInstanceOf(StringArgumentType.class, clientType(tree, "corner"));
        for (AskingClient client : List.of(AskingClient.of(player, tree.root()), AskingClient.since26_4(player, tree.root()))) {
            assertEquals(List.of("0", "64", "optional", "Steve"), client.complete("go ").completions());
            assertEquals(List.of("0", "64"), client.complete("go 1 ").completions());
            assertEquals(List.of("0", "64"), client.complete("go 1 2 ").completions());
        }
        assertEquals(List.of(new Corner(1, 2, 3)), run(tree, "go 1 2 3"));
        assertEquals(List.of("Steve"), run(tree, "go Steve"));
        assertInstanceOf(ArgumentTypes.blockPosition().getClass(), clientType(tree, "optional", "corner"));
        assertEquals(List.of("apple"), AskingClient.of(player, tree.root()).complete("go optional 1 2 3 ").completions());
    }

    /** The server follows the same words as without the type, whatever scopes the two arguments come from. */
    @ParameterizedTest
    @ValueSource(strings = {
            "build ", "build foo ", "build foo Steve ", "build foo Steve 7 ", "build 1 ", "build 1 2 ", "build 1 2 3 ", "build 1 2 3 4 ",
            "fill x ", "fill x Steve ", "fill x Steve 7 ", "fill x Steve 7 now ", "fill x Steve 7 now there ",
            "fill x 1 ", "fill x 1 2 ", "fill x 1 2 3 ", "fill x 1 2 3 4 ", "fill x 1 2 3 4 5 ", "fill x 1 2 3 4 5 6 ",
            "fill alone ", "fill alone 1 ", "fill alone 1 2 ", "fill alone 1 2 3 ", "fill alone a b c ",
            "play join ", "play join FOO ", "play join foo ", "play join FOO -silent ", "play join -silent FOO ",
            "play watch ", "play watch FOO ", "play watch foo ", "play watch FOO 7 ", "play watch foo 7 ",
            "move survival 1 2 3 ", "move survival 1 2 3 4 ", "move survival 1 2 3 4 5 ",
            "send Steve 1 ", "send Steve 1 2 ", "send survival 1 2 ", "send survival 1 2 3 ", "send survival 1 2 3 4 ",
            "visit ", "visit FOO ", "visit foo ", "visit foo 7 ",
            "play at ", "play at here ", "play at 1 ", "play at 1 2 ", "play at 1 2 3 ", "play at a b c "
    })
    void aTypeOfMinecraftTakesNoCompletionsAway(String line) {
        for (Object command : List.of(new BuildCommand(), new FillCommand(), new MoveCommand(), new SendCommand(), new VisitCommand(), new PlayCommand())) {
            String name = command.getClass().getAnnotation(RootCommand.class).value()[0];
            if (!line.startsWith(name + " ")) {
                continue;
            }
            var without = tree(command, name, builder -> builder);
            var with = tree(command, name, builder -> cornerIsPosition().apply(builder)
                                                              .brigadierType(Arena.class, argument -> ArgumentTypes.namespacedKey())
                                                              .brigadierType(Place.class, argument -> ArgumentTypes.blockPosition()));
            assertEquals(sorted(AskingClient.of(player, without.root()).complete(line)), sorted(AskingClient.of(player, with.root()).complete(line)));
            assertEquals(sorted(AskingClient.since26_4(player, without.root()).complete(line)),
                    sorted(AskingClient.since26_4(player, with.root()).complete(line)), "since 26.4");
        }
    }

    private static List<String> sorted(AskingClient.Window window) {
        return window.completions().stream().sorted().toList();
    }

    @Test
    void aValueOfSeveralWordsStaysTextWhereverAnotherArgumentGetsBesideIt() {
        var build = tree(new BuildCommand(), "build", cornerIsPosition());

        assertInstanceOf(StringArgumentType.class, clientType(build, "a", "corner"));
        assertEquals(List.of(new Corner(1, 2, 3)), run(build, "build 5 1 2 3 apple"));
        assertEquals(List.of("Steve"), run(build, "build foo Steve 7 now"));

        var fill = tree(new FillCommand(), "fill", cornerIsPosition());

        assertFalse(hasPosition(fill.command().getChild("x")));
        assertFalse(hasPosition(tree(new SendCommand(), "send", cornerIsPosition()).command()));
        assertInstanceOf(ArgumentTypes.blockPosition().getClass(), clientType(fill, "alone", "corner"));
        assertEquals(List.of(new Corner(1, 2, 3), new Corner(4, 5, 6)), run(fill, "fill x 1 2 3 4 5 6 apple"));
        assertEquals(List.of("Steve"), run(fill, "fill x Steve 7 now there fun"));
    }

    /** Most types that read one word with a cursor do not declare that. */
    @Test
    void aValueThatMayReadMoreWordsThanItDeclaresCountsAsOneWord() {
        var tree = tree(new PlayCommand(), "play", builder -> builder.brigadierType(Arena.class, argument -> ArgumentTypes.namespacedKey()));

        for (String subcommand : List.of("join", "watch")) {
            assertInstanceOf(ArgumentTypes.namespacedKey().getClass(), clientType(tree, subcommand, "arena"), subcommand);
            assertEquals(List.of(new Arena("FOO"), "apple"), run(tree, "play " + subcommand + " FOO apple"));
            assertEquals(List.of(new Arena("foo"), "apple"), run(tree, "play " + subcommand + " foo apple"));
        }
        assertEquals(List.of("foo", 7), run(tree, "play watch foo 7 now"));

        var visit = tree(new VisitCommand(), "visit", builder -> builder.brigadierType(Arena.class, argument -> ArgumentTypes.namespacedKey()));

        assertInstanceOf(ArgumentTypes.namespacedKey().getClass(), clientType(visit, "arena"));
        assertEquals(List.of("FOO", 7), run(visit, "visit FOO 7 now"));
    }

    /** One node cannot lead on behind the first word of a value and complete the second one as well. */
    @Test
    void aValueWithSeveralPossibleLengthsStaysText() {
        var tree = tree(new PlayCommand(), "play", builder -> builder.brigadierType(Place.class, argument -> ArgumentTypes.blockPosition()));

        assertInstanceOf(StringArgumentType.class, clientType(tree, "at", "place"));
        assertEquals(List.of(new Place("here"), "apple"), run(tree, "play at here apple"));
        assertEquals(List.of(new Place("1 2 3"), "apple"), run(tree, "play at 1 2 3 apple"));
    }

    private void assertRaiseRuns(BrigadierHarness tree) {
        assertEquals(List.of(new Percent(5), 2), run(tree, "raise 5 2"));
        assertEquals(List.of("five", GameMode.SURVIVAL, GameMode.CREATIVE), run(tree, "raise five survival creative"));
    }

    // ---------------------------------------------------------------- types that cannot be used

    private String refusal(BrigadierTypeFactory<BukkitCommandSource> factory) {
        TypePlugin.settings = builder -> builder.brigadierType(Percent.class, factory);
        imperat = MockBukkit.load(TypePlugin.class).imperat;
        assertEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability());

        String message = assertThrows(IllegalArgumentException.class, () -> imperat.registerCommand(new BrokenCommand())).getMessage();

        assertNull(imperat.getCommand("broken"));
        assertTrue(message.contains("'percent' of the command '/broken'"), message);
        return message;
    }

    @Test
    void aTypeThatMinecraftDoesNotKnowIsRefusedWhenTheCommandIsRegistered() {
        String message = refusal(argument -> new UnknownType());

        assertTrue(message.contains(UnknownType.class.getName()), message);
        assertTrue(message.contains("CustomArgumentType"), message);
    }

    @Test
    void aCustomTypeBehindAnotherOneIsUnwrapped() {
        var chain = new CustomArgumentType<String, Percent>() {
            @Override
            public String parse(StringReader reader) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ArgumentType<Percent> getNativeType() {
                return new PaperPercent();
            }
        };

        assertEquals(IntegerArgumentType.integer(0, 100),
                clientType(shop(builder -> builder.brigadierType(Percent.class, argument -> chain)), "percent", "percent"));
    }

    @Test
    void greedyTextIsRefusedForASingleValue() {
        assertTrue(refusal(argument -> StringArgumentType.greedyString()).contains("rest of the line"));
    }

    @Test
    void aFactoryHasToReturnAType() {
        assertTrue(refusal(argument -> null).contains("returned null"));
    }

    @Test
    void theOtherCommandsArePublished() {
        refusal(argument -> new UnknownType());
        imperat.registerCommand(new SellWithoutPercent());

        server.fireCommandsEvent(io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent.Cause.INITIAL);

        assertNotNull(server.node("plain"));
        assertNull(server.node("broken"));
    }

    @RootCommand("discount")
    public static final class DiscountCommand {

        @SubCommand("of")
        public void run(BukkitCommandSource source, @Named("percent") Discount discount) {
        }
    }

    @RootCommand("plain")
    public static final class SellWithoutPercent {

        @SubCommand("sub")
        public void run(BukkitCommandSource source) {
        }
    }
}
