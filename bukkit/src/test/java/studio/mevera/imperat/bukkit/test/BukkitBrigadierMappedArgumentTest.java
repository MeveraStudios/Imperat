package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.backend.modern.argument.PaperNativeArgumentType;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.exception.CommandException;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A type derived with {@code ArgumentType.map} looks the same to Brigadier and the client as the original one. */
class BukkitBrigadierMappedArgumentTest {

    private static final List<String> ARENAS = List.of("castle", "cave", "desert");

    private record Arena(String name) {

    }

    private record Title(String text) {

    }

    private record Region(double x, double w) {

    }

    private record Level(int value) {

    }

    private record Rank(int value) {

    }

    /** Parses on the server like any other type and tells the client that it takes a number. */
    private static final class LevelNumberType extends SimpleArgumentType<BukkitCommandSource, Integer>
            implements PaperNativeArgumentType {

        @Override
        public Integer parse(
                @NotNull studio.mevera.imperat.context.CommandContext<BukkitCommandSource> context,
                @NotNull Argument<BukkitCommandSource> argument,
                @NotNull String input
        ) throws CommandException {
            try {
                return Integer.parseInt(input);
            } catch (NumberFormatException e) {
                throw new CommandException("Not a number: '" + input + "'");
            }
        }

        @Override
        public @NotNull com.mojang.brigadier.arguments.ArgumentType<?> nativeType() {
            return new SuggestingNumber();
        }
    }

    private static final class SuggestingNumber implements com.mojang.brigadier.arguments.ArgumentType<Integer> {

        @Override
        public Integer parse(com.mojang.brigadier.StringReader reader) throws CommandSyntaxException {
            return IntegerArgumentType.integer(1).parse(reader);
        }

        @Override
        public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
            return builder.suggest("10").suggest("20").buildFuture();
        }
    }

    @RootCommand("mapped")
    private static final class MappedCommand {

        private Object received;

        @SubCommand("arena")
        public void arena(BukkitCommandSource source, @Named("arena") Arena arena) {
            received = arena;
        }

        @SubCommand("title")
        public void title(BukkitCommandSource source, @Named("title") @Greedy Title title) {
            received = title;
        }

        @SubCommand("region")
        public void region(BukkitCommandSource source, @Named("region") Region region, @Named("arena") Arena arena) {
            received = List.of(region, arena);
        }

        @SubCommand("level")
        public void level(BukkitCommandSource source, @Named("level") Level level) {
            received = level;
        }

        @SubCommand("rank")
        public void rank(BukkitCommandSource source, @Named("rank") Rank rank) {
            received = rank;
        }
    }

    private final MappedCommand command = new MappedCommand();
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        var config = imperat.config();
        config.registerArgType(Arena.class, ArgumentTypes.<BukkitCommandSource>string()
                .map(Arena.class, name -> ARENAS.contains(name) ? new Arena(name) : null)
                .withSuggestions((context, argument) -> ARENAS));
        config.registerArgType(Title.class, ArgumentTypes.<BukkitCommandSource>string().map(Title.class, Title::new));
        config.registerArgType(Region.class, new QuadCoordArgumentType().map(Region.class, coord -> new Region(coord.x(), coord.w())));
        config.registerArgType(Level.class, new LevelNumberType().map(Level.class, Level::new));
        config.registerArgType(Rank.class, new LevelNumberType()
                .map(Rank.class, Rank::new)
                .withSuggestions((context, argument) -> List.of("1", "2")));
        imperat.registerCommand(command);
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "mapped arena castle",
            "mapped title the last castle",
            "mapped region 1 2 3 4 castle",
            "mapped level 7",
            "mapped rank 7",
    })
    void acceptsWhatTheOriginalTypeTakes(String line) {
        for (var tree : List.of(onStrings(), onStrings().asClient(), onModernPaper())) {
            assertTrue(tree.accepts(player, line), line);
        }
    }

    @Test
    void runsWithTheMappedValue() {
        assertEquals(new Arena("cave"), run("mapped arena cave"));
        assertEquals(new Title("the last castle"), run("mapped title the last castle"));
        assertEquals(List.of(new Region(1, 4), new Arena("castle")), run("mapped region 1 2 3 4 castle"));
        assertEquals(new Level(7), run("mapped level 7"));
    }

    @Test
    void anUnknownValueIsRefusedByTheCommandAndNotByBrigadier() {
        assertTrue(onModernPaper().accepts(player, "mapped arena swamp"));

        assertTrue(imperat.execute(imperat.wrapSender(player), "mapped arena swamp").hasFailed());
        assertTrue(player.nextMessage().contains("Unknown Arena 'swamp'"));
    }

    @Test
    void keepsTheNativeTypeOfTheOriginal() {
        assertFalse(onModernPaper().accepts(player, "mapped level seven"));
        assertFalse(onModernPaper().accepts(player, "mapped rank seven"));
    }

    @Test
    void suggestsLikeTheOriginalUnlessItHasItsOwnSuggestions() {
        for (var tree : List.of(onStrings(), onModernPaper())) {
            assertEquals(List.of("castle", "cave"), tree.suggest(player, "mapped arena ca"));
            assertEquals(List.of("castle", "cave", "desert"), tree.suggest(player, "mapped region 1 2 3 4 "));
        }
        assertEquals(List.of("10", "20"), onModernPaper().suggest(player, "mapped level "));
        assertEquals(List.of("1", "2"), onModernPaper().suggest(player, "mapped rank "));
    }

    private Object run(String line) {
        command.received = null;
        assertFalse(imperat.execute(imperat.wrapSender(player), line).hasFailed(), line);
        return command.received;
    }

    private BrigadierHarness onStrings() {
        return new BrigadierHarness(imperat, "mapped");
    }

    private BrigadierHarness onModernPaper() {
        return new BrigadierHarness(new ModernPaperBrigadierManager<>(imperat), imperat, "mapped");
    }
}
