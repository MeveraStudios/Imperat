package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.ServerProcess;
import net.minestom.server.color.Color;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.ConsoleSender;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.coordinate.Point;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.listener.TabCompleteListener;
import net.minestom.server.network.NetworkBuffer;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket;
import net.minestom.server.network.player.GameProfile;
import net.minestom.server.network.player.PlayerConnection;
import net.minestom.server.particle.Particle;
import net.minestom.server.utils.entity.EntityFinder;
import net.minestom.server.utils.location.RelativeVec;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.ReadAs;
import studio.mevera.imperat.command.arguments.StringMode;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.exception.UnknownPlayerException;
import studio.mevera.imperat.responses.MinestomResponseKey;
import studio.mevera.imperat.responses.ResponseKey;

import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Registers, runs and completes commands through Minestom's own command manager, which does not need an open port.
 * The types a parameter can have are covered by {@link NativeArgumentTypesTest}.
 */
final class MinestomImperatTest {

    private final HomeCommand command = new HomeCommand();
    private final List<Component> toConsole = new ArrayList<>();
    private final ConsoleSender console = new RecordingConsole(toConsole);
    private MinestomImperat<MinestomCommandSource> imperat;

    @BeforeAll
    static void initServer() {
        MinecraftServer.init();
    }

    @BeforeEach
    void startImperat() {
        imperat = MinestomImperat.builder(MinecraftServer.process())
                          .permissionChecker((source, permission) ->
                                  permission == null || source.isConsole() || ((TestPlayer) source.origin()).permissions.contains(permission))
                          .build();
        imperat.registerCommand(command);
    }

    /** Minestom has a String type of its own, which follows the string modes too. */
    @Test
    void stringModeRejectsTheOtherQuote() {
        var strict = new StrictCommand();
        imperat.registerCommand(strict);

        imperat.execute(imperat.wrapSender(console), "strict 'a'");
        assertThat(strict.seen).isNull();
        imperat.execute(imperat.wrapSender(console), "strict \"a\"");
        assertThat(strict.seen).isEqualTo("a");
    }

    @RootCommand("strict")
    public static final class StrictCommand {

        private String seen;

        @Execute
        public void run(MinestomCommandSource source, @ReadAs(StringMode.DOUBLE_QUOTED_ONLY) String name) {
            seen = name;
        }
    }

    @AfterEach
    void unregisterCommands() {
        imperat.unregisterAllCommands();
    }

    // ---------------------------------------------------------------- registering

    @Test
    void registersTheCommandWithItsAliasesAndShortcuts() {
        var commands = MinecraftServer.getCommandManager();

        assertThat(commands.getCommand("home")).isInstanceOf(InternalMinestomCommand.class).isSameAs(commands.getCommand("h"));
        assertThat(commands.getCommand("homes")).isInstanceOf(InternalMinestomCommand.class);
    }

    @Test
    void registeringTheSameCommandAgainReplacesIt() {
        var before = MinecraftServer.getCommandManager().getCommand("home");

        imperat.registerSimpleCommand(imperat.getCommand("home"));

        assertThat(MinecraftServer.getCommandManager().getCommand("home")).isNotNull().isNotSameAs(before);
    }

    @Test
    void unregisteringRemovesEveryNameOfTheCommandOnly() {
        imperat.registerCommand(new OtherCommand());

        imperat.unregisterCommand("h");
        assertThat(registeredOf("home", "h", "homes", "other")).containsExactly("other");

        imperat.unregisterAllCommands();
        assertThat(registeredOf("home", "h", "homes", "other")).isEmpty();
    }

    private static List<String> registeredOf(String... names) {
        return Arrays.stream(names).filter(MinecraftServer.getCommandManager()::commandExists).toList();
    }

    // ---------------------------------------------------------------- executing

    @Test
    void runsASubcommandWithItsOptionalArgumentAndFlags() {
        execute(console, "home set base");
        assertThat(command.calls).containsExactly(Arrays.asList(console, "base", null, false, 3));

        command.calls.clear();
        execute(console, "h set base cosy -silent -limit 5");
        assertThat(command.calls).containsExactly(List.of(console, "base", "cosy", true, 5));
        assertThat(toConsole).isEmpty();
    }

    @Test
    void aCommandRunsWithoutArguments() {
        execute(console, "home");

        assertThat(command.calls).containsExactly(List.of("home"));
    }

    @Test
    void aShortcutRunsItsSubcommand() {
        execute(console, "homes");

        assertThat(toConsole).containsExactly(Component.text("No homes yet"));
    }

    @Test
    void theMessageForAnUnknownPlayerCanBeChanged() {
        imperat.registerCommand(new FindCommand());

        execute(console, "find Ann");
        imperat.config().setResponseContentResolver((key, context, defaultText) ->
                key.getKey().equals(MinestomResponseKey.UNKNOWN_PLAYER.getKey()) ? "%input% ist nicht da" : null);
        execute(console, "find Ann");

        assertThat(toConsole).containsExactly(
                Component.text("A player with the name 'Ann' is not online.", NamedTextColor.RED),
                Component.text("Ann ist nicht da", NamedTextColor.RED));
    }

    @Test
    void textsThatAreSetOnTheBuilderReplaceThoseOfMinestom() {
        var texts = MinestomImperat.builder(MinecraftServer.process())
                            .contextualResponse(ResponseKey.INVALID_BOOLEAN,
                                    context -> context.source().isConsole() ? "'%input%' ist weder wahr noch falsch" : null)
                            .response(MinestomResponseKey.INVALID_COLOR, () -> "Keine Farbe: %input%")
                            .build();
        texts.registerCommand(new LampCommand());
        var ann = new TestPlayer("Ann");

        texts.execute(texts.wrapSender(console), "lamp maybe");
        texts.execute(texts.wrapSender(ann), "lamp maybe");

        assertThat(toConsole).extracting(MinestomImperatTest::textOf).containsExactly("'maybe' ist weder wahr noch falsch");
        assertThat(ann.messages).extracting(MinestomImperatTest::textOf).containsExactly("Invalid boolean 'maybe'");
        assertThat(defaultTextOf(texts, MinestomResponseKey.INVALID_COLOR)).isEqualTo("Keine Farbe: %input%");
        texts.unregisterAllCommands();
    }

    @Test
    void theTypesOfMinestomBringTheirTexts() {
        assertThat(defaultTextOf(imperat, MinestomResponseKey.INVALID_COLOR)).isEqualTo("Invalid color '%input%'");
        assertThat(defaultTextOf(imperat, ResponseKey.INVALID_ENUM)).isEqualTo("Invalid enum value '%input%'");
    }

    private static String defaultTextOf(MinestomImperat<MinestomCommandSource> imperat, ResponseKey key) {
        var context = imperat.config().getContextFactory().createDummyContext(imperat);
        return imperat.config().getResponseRegistry().getResponse(key).getText(context, null);
    }

    @Test
    void withoutThePermissionMinestomHidesTheCommand() {
        TestPlayer guest = new TestPlayer("Guest");

        execute(guest, "home");
        execute(guest, "home set base");
        execute(guest, "home clear");

        assertThat(command.calls).isEmpty();
        assertThat(treeOf(guest).nodes()).as("only the root").hasSize(1);
    }

    @Test
    void aSubcommandNeedsItsOwnPermissionToo() {
        execute(new TestPlayer("Ann", "home.use"), "home clear");
        assertThat(command.calls).isEmpty();

        execute(new TestPlayer("Admin", "home.use", "home.clear"), "home clear");
        assertThat(command.calls).containsExactly(List.of("clear"));
    }

    @Test
    void byDefaultOnlyTheConsoleHasPermissions() {
        imperat.unregisterAllCommands();
        imperat = MinestomImperat.builder(MinecraftServer.process()).build();
        imperat.registerCommand(command);

        execute(new TestPlayer("Ann", "home.use"), "home");
        assertThat(command.calls).isEmpty();

        execute(console, "home");
        assertThat(command.calls).hasSize(1);
    }

    @Test
    void missingAndWrongInputIsReportedToTheSender() {
        execute(console, "home set");
        assertThat(toConsole).isNotEmpty().allSatisfy(message -> assertThat(message.color()).isEqualTo(NamedTextColor.RED));

        toConsole.clear();
        execute(console, "home set base cosy -limit many");
        assertThat(toConsole).singleElement().satisfies(message -> assertThat(textOf(message)).contains("many"));
        assertThat(command.calls).isEmpty();
    }

    // ---------------------------------------------------------------- senders

    @Test
    void aCommandForPlayersRefusesTheConsole() {
        imperat.registerCommand(new OtherCommand());
        TestPlayer ann = new TestPlayer("Ann");

        execute(ann, "other player");
        assertThat(ann.messages).containsExactly(Component.text("Ann"));

        execute(console, "other player");
        assertThat(toConsole).containsExactly(Component.text("Only players can do this!"));
    }

    @Test
    void aCommandForTheConsoleRefusesPlayers() {
        imperat.registerCommand(new OtherCommand());
        TestPlayer ann = new TestPlayer("Ann");

        execute(console, "other console");
        assertThat(toConsole).containsExactly(Component.text("console"));

        execute(ann, "other console");
        assertThat(ann.messages).containsExactly(Component.text("Only console can do this!"));
    }

    @Test
    void completesOnlyWhatTheKindOfSenderCanRun() {
        imperat.registerCommand(new OtherCommand());

        assertThat(imperat.autoComplete(imperat.wrapSender(console), "other ").join()).containsExactly("console");
        assertThat(imperat.autoComplete(imperat.wrapSender(new TestPlayer("Ann")), "other ").join()).containsExactly("player");
    }

    // ---------------------------------------------------------------- the client

    @Test
    void completesArgumentsThroughMinestom() {
        assertThat(suggest(console, "/home set ")).contains("base", "farm");
        assertThat(suggest(console, "/home set b")).containsExactly("base");
        assertThat(suggest(console, "/h set f")).containsExactly("farm");
        assertThat(suggest(console, "/home set base cosy -s")).contains("-silent");
    }

    /** If the server has to answer, the client leaves out the items, blocks and positions it would suggest by itself. */
    @Test
    void theClientCompletesMinecraftTypesByItself() throws ReflectiveOperationException {
        imperat.registerCommand(new NativeCommand());

        assertThat(suggestionTypes()).containsAllEntriesOf(Map.of(
                "item", "", "block", "", "particle", "", "color", "", "textColor", "",
                "entity", "", "finder", "", "point", "", "relative", ""));
    }

    @Test
    void theServerCompletesWhatTheClientCannotKnow() throws ReflectiveOperationException {
        imperat.registerCommand(new NativeCommand());

        String askServer = "minecraft:ask_server";
        assertThat(suggestionTypes()).containsAllEntriesOf(Map.of(
                "name", askServer, "text", askServer, "number", askServer, "id", askServer,
                "flag", askServer, "mode", askServer, "kit", askServer, "warp", askServer));
        assertThat(suggest(console, "/native server ")).contains("hello");
        assertThat(suggest(console, "/native server hello 1 ")).contains("-silent");
        assertThat(suggest(console, "/native server hello 1 " + new UUID(0, 1) + " t")).containsExactly("true");
        assertThat(suggest(console, "/native server hello 1 " + new UUID(0, 1) + " true CR")).containsExactly("CREATIVE");
    }

    @Test
    void suggestionsOfTheParameterReplaceThoseOfTheClient() {
        imperat.registerCommand(new NativeCommand());

        assertThat(suggest(console, "/native suggested ")).containsExactly("diamond", "dirt");
        assertThat(suggest(console, "/native suggested di")).contains("diamond", "dirt");
        assertThat(suggest(console, "/native suggested diamond ")).containsExactly("1 2 3");
    }

    /** As long as the next argument is missing or incomplete, older versions ask the last one that was read. */
    @Test
    void theServerCompletesWhatFollowsAMinecraftType() throws ReflectiveOperationException {
        imperat.registerCommand(new FollowedCommand());

        assertThat(suggestionTypes()).containsAllEntriesOf(Map.of(
                "item", "", "point", "", "block", "", "entity", "", "amount", "minecraft:ask_server", "with", "minecraft:ask_server"));
        for (String first : List.of("give diamond", "give-optional diamond", "at 1 2 3", "at ~ ~1 ~", "place stone", "heal @s")) {
            assertThat(suggest(console, "/followed " + first + " ")).as(first).containsExactly("1", "64");
            assertThat(suggest(console, "/followed " + first + " 6")).as(first).containsExactly("64");
        }
        for (String first : List.of("combine diamond", "drop 1 2 3")) {
            assertThat(suggest(console, "/followed " + first + " ")).as(first).containsExactly("dirt", "stone");
            assertThat(suggest(console, "/followed " + first + " d")).as(first).contains("dirt").doesNotContain("1");
        }
    }

    /** A client that cannot read the command tree is disconnected as soon as it joins. */
    @Test
    void theClientCanReadTheCommandTree() {
        imperat.registerCommand(new NativeCommand());
        DeclareCommandsPacket tree = treeOf(new TestPlayer("Admin", "home.use", "home.clear"));
        byte[] sent = NetworkBuffer.makeArray(DeclareCommandsPacket.SERIALIZER, tree);

        NetworkBuffer received = NetworkBuffer.wrap(sent, 0, sent.length);
        DeclareCommandsPacket read = DeclareCommandsPacket.SERIALIZER.read(received);

        assertThat(received.readableBytes()).isZero();
        assertThat(read.nodes()).hasSameSizeAs(tree.nodes());
        assertThat(NetworkBuffer.makeArray(DeclareCommandsPacket.SERIALIZER, read)).isEqualTo(sent);
    }

    // ---------------------------------------------------------------- the platform

    @Test
    void wrapsTheSendersOfThePlatform() {
        TestPlayer ann = new TestPlayer("Ann");

        MinestomCommandSource player = imperat.wrapSender(ann);
        assertThat(player.name()).isEqualTo("Ann");
        assertThat(player.uuid()).isEqualTo(ann.getUuid());
        assertThat(player.origin()).isSameAs(ann);
        assertThat(player.asPlayer()).isSameAs(ann);
        assertThat(player.isConsole()).isFalse();

        MinestomCommandSource dummy = imperat.createDummySender();
        assertThat(dummy.origin()).isSameAs(MinecraftServer.getCommandManager().getConsoleSender());
        assertThat(dummy.isConsole()).isTrue();

        assertThatThrownBy(() -> imperat.wrapSender("Ann")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void repliesInTheColorOfTheirKind() {
        MinestomCommandSource source = imperat.wrapSender(console);

        source.reply("fine");
        source.reply(Component.text("component"));
        source.warn("careful");
        source.error("no");

        assertThat(toConsole).containsExactly(
                Component.text("fine"), Component.text("component"),
                Component.text("careful", NamedTextColor.YELLOW), Component.text("no", NamedTextColor.RED));
    }

    @Test
    void shuttingDownStopsTheServer() {
        List<String> called = new ArrayList<>();
        ServerProcess process = (ServerProcess) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ServerProcess.class}, (proxy, method, arguments) -> {
                    called.add(method.getName());
                    return null;
                });

        MinestomImperat.builder(process).build().shutdownPlatform();

        assertThat(called).containsExactly("stop");
    }

    private static void execute(CommandSender sender, String input) {
        MinecraftServer.getCommandManager().execute(sender, input);
    }

    /** What Minestom sends to a player who joins. */
    private static DeclareCommandsPacket treeOf(Player player) {
        return MinecraftServer.getCommandManager().createDeclareCommandsPacket(player);
    }

    /**
     * Who completes each argument of the command {@code native}: the server, or the client if the text is empty.
     * The nodes are a class with public fields in the older tested version and a record in the newer one.
     */
    private static Map<String, String> suggestionTypes() throws ReflectiveOperationException {
        Map<String, String> types = new HashMap<>();
        for (Object node : treeOf(new TestPlayer("Ann")).nodes()) {
            types.put(fieldOf(node, "name"), fieldOf(node, "suggestionsType"));
        }
        return types;
    }

    private static String fieldOf(Object node, String name) throws ReflectiveOperationException {
        var field = node.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (String) field.get(node);
    }

    /** What Minestom answers when the client asks for completions. */
    private static List<String> suggest(CommandSender sender, String input) {
        var suggestion = TabCompleteListener.getSuggestion(sender, input);
        return suggestion == null ? List.of() : suggestion.getEntries().stream().map(SuggestionEntry::getEntry).toList();
    }

    private static String textOf(Component message) {
        return ((TextComponent) message).content();
    }

    @RootCommand("find")
    public static final class FindCommand {

        @Execute
        public void find(MinestomCommandSource source, @Named("name") String name) throws UnknownPlayerException {
            throw new UnknownPlayerException(name);
        }
    }

    @RootCommand("lamp")
    public static final class LampCommand {

        @Execute
        public void lamp(MinestomCommandSource source, @Named("on") boolean on) {
            source.reply("on: " + on);
        }
    }

    private static final class RecordingConsole extends ConsoleSender {

        private final List<Component> messages;

        private RecordingConsole(List<Component> messages) {
            this.messages = messages;
        }

        @Override
        public void sendMessage(@NotNull String message) {
            messages.add(Component.text(message));
        }

        @Override
        public void sendMessage(@NotNull Component message) {
            messages.add(message);
        }
    }

    private static final class TestPlayer extends Player {

        private final Set<String> permissions;
        private final List<Component> messages = new ArrayList<>();

        private TestPlayer(String name, String... permissions) {
            super(new NoConnection(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
            this.permissions = Set.of(permissions);
        }

        @Override
        public void sendMessage(@NotNull Component message) {
            messages.add(message);
        }
    }

    private static final class NoConnection extends PlayerConnection {

        @Override
        public void sendPacket(@NotNull SendablePacket packet) {
        }

        @Override
        public @NotNull SocketAddress getRemoteAddress() {
            return InetSocketAddress.createUnresolved("localhost", 25565);
        }
    }

    @RootCommand({"home", "h"})
    @Permission("home.use")
    public static final class HomeCommand {

        private final List<List<Object>> calls = new ArrayList<>();

        @Execute
        public void home(MinestomCommandSource source) {
            calls.add(List.of("home"));
        }

        @SubCommand("set")
        public void set(MinestomCommandSource source, @Named("name") @Suggest({"base", "farm"}) String name,
                @Named("note") @Optional String note, @Switch({"silent", "s"}) boolean silent, @Flag({"limit", "l"}) @Default("3") int limit) {
            calls.add(Arrays.asList(source.origin(), name, note, silent, limit));
        }

        @SubCommand("clear")
        @Permission("home.clear")
        public void clear(MinestomCommandSource source) {
            calls.add(List.of("clear"));
        }

        @SubCommand("list")
        @Shortcut("homes")
        public void list(MinestomCommandSource source) {
            source.reply("No homes yet");
        }
    }

    @RootCommand("other")
    public static final class OtherCommand {

        @SubCommand("player")
        public void player(Player player) {
            player.sendMessage(Component.text(player.getUsername()));
        }

        @SubCommand("console")
        public void console(ConsoleSender console) {
            console.sendMessage(Component.text("console"));
        }
    }

    /** Only its tree and its completions are of interest. */
    @RootCommand("native")
    public static final class NativeCommand {

        @SubCommand("client")
        public void client(
                MinestomCommandSource source, @Named("item") ItemStack item, @Named("block") Block block, @Named("particle") Particle particle,
                @Named("color") Color color, @Named("textColor") NamedTextColor textColor, @Named("entity") Entity entity,
                @Named("finder") EntityFinder finder, @Named("point") Point point, @Named("relative") RelativeVec relative
        ) {
        }

        @SubCommand("server")
        public void server(
                MinestomCommandSource source, @Named("text") @Suggest("hello") String text, @Named("number") int number, @Named("id") UUID id,
                @Named("flag") boolean flag, @Named("mode") GameMode mode, @Named("name") String name, @Switch("silent") boolean silent
        ) {
        }

        @SubCommand("suggested")
        public void suggested(
                MinestomCommandSource source, @Named("kit") @Suggest({"diamond", "dirt"}) ItemStack kit, @Named("warp") @Suggest("1 2 3") Point warp
        ) {
        }
    }

    /** Arguments with suggestions behind arguments that the client completes. Only its completions are of interest. */
    @RootCommand("followed")
    public static final class FollowedCommand {

        @SubCommand("give")
        public void give(MinestomCommandSource source, @Named("item") ItemStack item, @Named("amount") @Suggest({"1", "64"}) int amount) {
        }

        @SubCommand("give-optional")
        public void giveOptional(
                MinestomCommandSource source, @Named("item") ItemStack item, @Named("amount") @Suggest({"1", "64"}) @Optional Integer amount
        ) {
        }

        @SubCommand("at")
        public void at(MinestomCommandSource source, @Named("point") Point point, @Named("amount") @Suggest({"1", "64"}) int amount) {
        }

        @SubCommand("place")
        public void place(MinestomCommandSource source, @Named("block") Block block, @Named("amount") @Suggest({"1", "64"}) int amount) {
        }

        @SubCommand("heal")
        public void heal(MinestomCommandSource source, @Named("entity") EntityFinder entity, @Named("amount") @Suggest({"1", "64"}) int amount) {
        }

        @SubCommand("combine")
        public void combine(
                MinestomCommandSource source, @Named("item") ItemStack item, @Named("with") @Suggest({"dirt", "stone"}) ItemStack with
        ) {
        }

        @SubCommand("drop")
        public void drop(
                MinestomCommandSource source, @Named("point") Point point, @Named("with") @Suggest({"dirt", "stone"}) ItemStack with
        ) {
        }
    }
}
