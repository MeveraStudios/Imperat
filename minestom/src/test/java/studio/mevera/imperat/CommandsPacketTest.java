package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import net.minestom.server.MinecraftServer;
import net.minestom.server.command.ArgumentParserType;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.item.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Sends the commands packet through the network buffer. A client that cannot read it is disconnected when it joins. Every
 * look at the tree of a {@link TestClient} also checks that the packet reads back to what the server has written.
 */
final class CommandsPacketTest {

    private final TestClient client = new TestClient("Ann");
    private MinestomImperat<MinestomCommandSource> imperat;

    @BeforeAll
    static void initServer() {
        MinecraftServer.init();
    }

    @BeforeEach
    void startImperat() {
        imperat = MinestomImperat.builder(MinecraftServer.process()).permissionChecker((source, permission) -> true).build();
    }

    @AfterEach
    void unregisterCommands() {
        imperat.unregisterAllCommands();
    }

    /** The protocol of 1.21.11 and the one of 26.4, in which strings have three parsers, and times and positions new properties. */
    static Stream<Arguments> parsers() {
        Set<String> names = Arrays.stream(ArgumentParserType.values()).map(Enum::name).collect(Collectors.toSet());
        boolean newProtocol = names.contains("QUOTED_STRING");
        String string = newProtocol ? "QUOTED_STRING" : "STRING 01";
        String color = names.contains("TEAM_COLOR") ? "TEAM_COLOR" : "COLOR";
        return Stream.of(
                arguments("string", string),
                arguments("integer", "INTEGER 00"),
                arguments("double", "DOUBLE 00"),
                arguments("float", "FLOAT 00"),
                arguments("long", "LONG 00"),
                arguments("boxed-long", "LONG 00"),
                arguments("time", newProtocol ? "TIME 03000000007fffffff" : "TIME 00000000"),
                arguments("color", color),
                arguments("text-color", color),
                arguments("named-color", color),
                arguments("style", color),
                arguments("key", "RESOURCE_LOCATION"),
                arguments("particle", "PARTICLE"),
                arguments("block", "BLOCK_STATE"),
                arguments("item", "ITEM_STACK"),
                arguments("component", "COMPONENT"),
                arguments("nbt", "NBT_TAG"),
                arguments("nbt-compound", "NBT_COMPOUND_TAG"),
                arguments("relative", newProtocol ? "VEC3 00" : "VEC3"),
                arguments("point", "BLOCK_POS"),
                arguments("entity", "ENTITY 00"),
                arguments("entities", "ENTITY 00"),
                // types that the core or the user has another argument for than Minestom
                arguments("bool", string),
                arguments("uuid", string),
                arguments("game-mode", string),
                arguments("duration", string),
                arguments("future-text", newProtocol ? "GREEDY_STRING" : "STRING 02"),
                arguments("words", newProtocol ? "GREEDY_STRING" : "STRING 02")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parsers")
    void announcesTheParserWithItsProperties(String type, String parser) {
        imperat.registerCommand(new NativeArgumentTypesTest.ReadCommand());

        assertThat(client.node("read", type, "value").parserAndProperties()).isEqualTo(parser);
    }

    @Test
    void keepsThePropertiesOfAnArgumentTypeOfTheUser() {
        imperat.config().registerArgType(StackSize.class, new MinestomArgumentType<>(
                StackSize.class, (type, id) -> ArgumentType.Integer(id).between(1, 64).map(StackSize::new), 1));
        imperat.registerCommand(new StackCommand());

        assertThat(client.node("stack", "size").parserAndProperties()).isEqualTo("INTEGER 030000000100000040");
    }

    /** Minestom recognizes an enum by its class, and sends its constants as literals. */
    @Test
    void sendsAnArgumentWithoutAParserOfItsOwn() {
        imperat.config().registerArgType(Direction.class, new MinestomArgumentType<>(
                Direction.class, (type, id) -> ArgumentType.Enum(id, Direction.class), 1));
        imperat.registerCommand(new TurnCommand());

        assertThat(client.tree()).isEqualTo("turn{LEFT{<times?>}, RIGHT{<times?>}}");
    }

    @Test
    void sendsSubcommandsAliasesAndOptionalArguments() {
        imperat.registerCommand(new HomeCommand());

        assertThat(client.tree()).isEqualTo("home{delete{<name?>}, s{<name?>{<note?>}}, set{<name?>{<note?>}}}");
    }

    @Test
    void pathwaysShareTheirFirstArguments() {
        imperat.registerCommand(new PayCommand());

        assertThat(client.tree()).isEqualTo("pay{<amount?>{<note?>, <times>}}");
    }

    @Test
    void aLiteralMayStandBetweenArguments() {
        imperat.registerCommand(new CopyCommand());

        assertThat(client.tree()).contains("copy{<from?>{to{<target?>}, into{<target?>}}}");
    }

    @Test
    void aSubcommandFollowsTheArgumentItIsAttachedTo() {
        imperat.registerCommand(new RankCommand());

        assertThat(client.tree()).isEqualTo("rank{<player?>{give{<rank?>{<flags?>}, <flags>}, g{<rank?>{<flags?>}, <flags>}}}");
    }

    /** One of several arguments asks the server, because the client gives up the question of one for that of the next. */
    @Test
    void flagsMayStandAtEveryPosition() {
        imperat.registerCommand(new FlagCommand());

        assertThat(client.tree()).contains(
                "give{<item>{<flags?>}, <flags?>}", "count{<number?>{<flags?>}, <flags>}", "say{<text?>}", "list{<flags?>}");
    }

    /** Minestom fails if an argument is called like something before it, and the client if it is called like something beside it. */
    @Test
    void namesAreNotRepeated() {
        imperat.registerCommand(new RepeatCommand());

        assertThat(client.tree()).isEqualTo("repeat{list, item{<item_2?>{<repeat?>}}, <list_2?>}");
    }

    enum Direction {
        LEFT, RIGHT
    }

    @RootCommand("turn")
    public static final class TurnCommand {

        @Execute
        public void turn(MinestomCommandSource source, @Named("direction") Direction direction, @Named("times") int times) {
        }
    }

    @RootCommand("home")
    public static final class HomeCommand {

        @SubCommand({"set", "s"})
        public void set(MinestomCommandSource source, @Named("name") String name, @Named("note") @Optional String note) {
        }

        @SubCommand("delete")
        public void delete(MinestomCommandSource source, @Named("name") String name) {
        }
    }

    @RootCommand("pay")
    public static final class PayCommand {

        @Execute
        public void pay(MinestomCommandSource source, @Named("amount") int amount, @Named("times") int times) {
        }

        @Execute
        public void note(MinestomCommandSource source, @Named("amount") int amount, @Named("note") @Greedy String note) {
        }
    }

    @RootCommand("copies")
    public static final class CopyCommand {

        @PathwayCommand("copy <from> to|into <target>")
        public void copy(MinestomCommandSource source, int from, int target) {
        }
    }

    @RootCommand("rank")
    public static final class RankCommand {

        @Execute
        public void show(MinestomCommandSource source, @Named("player") String player) {
        }

        @SubCommand(value = {"give", "g"}, attachTo = "<player>")
        public void give(MinestomCommandSource source, @Named("rank") String rank, @Switch("silent") boolean silent) {
        }
    }

    @RootCommand("flag")
    public static final class FlagCommand {

        @SubCommand("give")
        public void give(MinestomCommandSource source, @Named("item") ItemStack item, @Switch("silent") boolean silent) {
        }

        @SubCommand("count")
        public void count(MinestomCommandSource source, @Named("number") int number, @Switch("silent") boolean silent) {
        }

        @SubCommand("say")
        public void say(MinestomCommandSource source, @Named("text") @Greedy @Suggest("hello") String text, @Switch("silent") boolean silent) {
        }

        @SubCommand("list")
        public void list(MinestomCommandSource source, @Switch("silent") boolean silent) {
        }
    }

    @RootCommand("repeat")
    public static final class RepeatCommand {

        @Execute
        public void repeat(MinestomCommandSource source, @Named("list") String list) {
        }

        @SubCommand("item")
        public void item(MinestomCommandSource source, @Named("item") String item, @Named("repeat") int repeat) {
        }

        @SubCommand("list")
        public void list(MinestomCommandSource source) {
        }
    }

    record StackSize(int value) {

    }

    @RootCommand("stack")
    public static final class StackCommand {

        @Execute
        public void stack(MinestomCommandSource source, @Named("size") StackSize size) {
        }
    }
}
