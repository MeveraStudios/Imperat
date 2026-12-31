package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.backend.modern.argument.PaperArgumentType;
import studio.mevera.imperat.backend.modern.argument.PaperBukkitArgumentType;

import java.util.List;

/** A native Paper type reads its own number of tokens, also as the value of a flag. */
class PaperPositionFlagTest {

    record Position(int x, int y, int z) {

    }

    /** Reads three space-separated numbers like the vanilla block position, which needs a server. */
    private static final class NativePosition implements ArgumentType<Position> {

        @Override
        public Position parse(StringReader reader) throws CommandSyntaxException {
            int x = reader.readInt();
            reader.expect(' ');
            int y = reader.readInt();
            reader.expect(' ');
            return new Position(x, y, reader.readInt());
        }
    }

    private static String handled;

    @RootCommand("place")
    public static final class PlaceCommand {

        @Execute
        public void place(BukkitCommandSource source, @Named("block") @Suggest("stone") String block,
                @Flag("at") @Suggest("~") Position at) {
            handled = block + " " + at;
        }
    }

    private BukkitImperat<BukkitCommandSource> imperat;
    private BukkitCommandSource source;

    @BeforeEach
    void setUp() {
        handled = null;
        var server = MockBukkit.mock();
        imperat = MockBukkit.load(TestImperatPlugin.class).getImperat();
        imperat.config().registerArgType(Position.class,
                PaperBukkitArgumentType.of(Position.class, PaperArgumentType.identity(new NativePosition())));
        imperat.registerCommand(new PlaceCommand());
        source = imperat.wrapSender(server.addPlayer("TestPlayer"));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @CsvSource({"place stone -at 1 2 3", "place -at 1 2 3 stone"})
    void theFlagTakesTheWholePosition(String line) {
        assertNull(imperat.execute(source, line).getError());
        assertEquals("stone " + new Position(1, 2, 3), handled);
    }

    @ParameterizedTest
    @CsvSource({"place stone -at 1 2", "place stone -at 1 2 3 4"})
    void anotherNumberOfTokensIsRejected(String line) {
        assertTrue(imperat.execute(source, line).hasFailed());
        assertNull(handled);
    }

    @Test
    void completionFollowsThePosition() {
        assertEquals(List.of("~"), imperat.autoComplete(source, "place -at 1 2 ").join());
        assertEquals(List.of("stone"), imperat.autoComplete(source, "place -at 1 2 3 ").join());
    }
}
