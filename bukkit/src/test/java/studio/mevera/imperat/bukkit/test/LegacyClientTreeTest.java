package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Secret;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.bukkit.test.commands.EitherCoordCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagCollisionBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagNamedLiteralsCmd;
import studio.mevera.imperat.bukkit.test.commands.FlagNodeNamesCmd;
import studio.mevera.imperat.bukkit.test.commands.GreedyAliasBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.GreedyWithSwitchBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.LocationCmd;
import studio.mevera.imperat.bukkit.test.commands.MessageBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.MessageSelectorBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.MultiTokenBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.OptionalDuplicationCmd;
import studio.mevera.imperat.bukkit.test.commands.OverloadPermissionCmd;
import studio.mevera.imperat.bukkit.test.commands.PermissionBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.QuadCoord;
import studio.mevera.imperat.bukkit.test.commands.QuadCoordArgumentType;
import studio.mevera.imperat.bukkit.test.commands.RealMessageBrigadierCmd;
import studio.mevera.imperat.bukkit.test.commands.SameNameDifferentTypeCmd;
import studio.mevera.imperat.bukkit.test.commands.SameNamedOverloadsCmd;
import studio.mevera.imperat.bukkit.test.commands.SwitchAndFlagCmd;
import studio.mevera.imperat.bukkit.test.commands.TellCmd;
import studio.mevera.imperat.bukkit.test.commands.TestCmd;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/** What a client before 1.20.5 gets to know about a command, and what it can do with that. */
abstract class LegacyClientTreeTest {

    private static final List<String> WORDS = List.of(
            "minecraft:stone", "@p", "@a[name=x,distance=..5]", "~", "^1", "*", "50%", "\"two words\"", "'it is'", "ünï✔", "5", "-5",
            "true", "name", "-silent", "-amount", "-amount=5", "-unknown", "--", "a,b;c", "{x:1}"
    );

    @RootCommand({"kit", "kits"})
    public static class Kit {

        private String lastCall;

        @Execute
        public void give(
                BukkitCommandSource source,
                @Named("item") @Suggest({"minecraft:stone", "minecraft:stick"}) String item,
                @Optional @Named("target") @Suggest({"@p", "Steve"}) String target,
                @Flag({"amount", "a"}) @Suggest({"16", "64"}) Integer amount,
                @Switch({"silent", "s"}) boolean silent
        ) {
            lastCall = "give " + item + " " + target + " " + amount + " " + silent;
        }

        @SubCommand({"reload", "rl"})
        public void reload(BukkitCommandSource source) {
            lastCall = "reload";
        }

        @SubCommand("edit")
        @Permission("kit.edit")
        public void edit(BukkitCommandSource source, @Named("name") String name) {
            lastCall = "edit " + name;
        }

        @SubCommand("debug")
        @Secret
        public void debug(BukkitCommandSource source) {
            lastCall = "debug";
        }
    }

    /** Nothing but subcommands, which the client could complete on its own. */
    @RootCommand("menu")
    public static class Menu {

        @SubCommand("open")
        public void open(BukkitCommandSource source) {
        }

        @SubCommand("close")
        @Permission("menu.close")
        public void close(BukkitCommandSource source) {
        }

        @SubCommand("debug")
        @Secret
        public void debug(BukkitCommandSource source) {
        }
    }

    @RootCommand("vault")
    public static class Vault {

        @Execute
        @Permission("vault.admin")
        public void byKey(BukkitCommandSource source, @Named("key") Integer key) {
        }

        @Execute
        @Permission("vault.use")
        public void byOwner(BukkitCommandSource source, @Named("owner") @Suggest({"Alex", "Steve"}) String owner) {
        }
    }

    @RootCommand("mail")
    public static class Mail {

        @SubCommand("send")
        public void send(
                BukkitCommandSource source,
                @Named("to") @Suggest({"Alex", "Steve"}) String to,
                @Switch("urgent") boolean urgent,
                @Flag("color") @Suggest({"red", "blue"}) String color,
                @Named("text") @Suggest({"good day", "good night", "bye"}) @Greedy String text
        ) {
        }
    }

    @RootCommand("clash")
    public static class NamedLikeTheRest {

        @Execute
        public void run(BukkitCommandSource source, @Named("arguments") String value, @Switch("silent") boolean silent) {
        }

        @SubCommand("sub")
        public static class Sub {

            @Execute
            public void run(BukkitCommandSource source, @Switch("silent") boolean silent) {
            }

            @SubCommand("arguments")
            public void literal(BukkitCommandSource source) {
            }
        }
    }

    private final Kit kit = new Kit();
    private BukkitImperat<BukkitCommandSource> imperat;
    private PlayerMock player;

    /** Makes {@code server} one that Imperat has the backend for. */
    protected abstract BukkitImperat<BukkitCommandSource> start(ServerMock server);

    protected abstract void stop();

    /** The nodes in the server's dispatcher, which gets those of all commands that are registered by now. */
    protected abstract RootCommandNode<PlayerMock> tree();

    /** Whether the server hands the line over to Imperat. */
    protected abstract boolean serverAccepts(PlayerMock player, String line);

    protected abstract void run(PlayerMock player, String line);

    @BeforeEach
    void setUp() {
        ServerMock server = MockBukkit.mock();
        imperat = start(server);
        player = server.addPlayer("Steve");
        List.of(kit, new Menu(), new Vault(), new Mail(), new NamedLikeTheRest()).forEach(imperat::registerCommand);
        tree();
    }

    protected final PlayerMock player() {
        return player;
    }

    protected final BukkitImperat<BukkitCommandSource> imperat() {
        return imperat;
    }

    private LegacyClient client() {
        return new LegacyClient(tree(), player);
    }

    @AfterEach
    void tearDown() {
        stop();
        MockBukkit.unmock();
    }

    private void grant(String... permissions) {
        for (String permission : permissions) {
            player.addAttachment(imperat.getPlatform(), permission, true);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"kit", "menu", "vault", "mail", "clash"})
    void theTreeOnlyHasArgumentTypesOfMinecraft(String command) {
        assertReadable(tree().getChild(command), command);
    }

    private static void assertReadable(CommandNode<?> node, String path) {
        if (node instanceof ArgumentCommandNode<?, ?> argument) {
            assertEquals("com.mojang.brigadier.arguments", argument.getType().getClass().getPackageName(), path);
        }
        assertNull(node.getRedirect(), path);
        node.getChildren().forEach(child -> assertReadable(child, path + " " + child.getName()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/kit minecraft:stone",
            "/kit minecraft:stone @p",
            "/kit stone @a[distance=..5,name=\"x\"]",
            "/kit ~ *",
            "/kit 100% ^",
            "/kit #ünïcode§ ✔",
            "/kit \"two words\" 'two words'",
            "/kit --silent minecraft:stone",
            "/kit -s stone -a 5 @p",
            "/kit -amount 5 stone @p -silent",
            "/kit -amount=5 stone",
            "/kit stone -a=5 @p",
            "/kit reload",
            "/kit rl",
            "/kit RELOAD",
            "/kit \"reload\"",
            "/kit reload @p",
            "/kit reload -s @p",
            "/kit debug",
            "/kit DEBUG",
            "/menu OPEN",
            "/menu debug",
            "/mail send @p Hey, how are you? :)",
            "/mail send Alex -urgent -color red it's \"done\"!",
            "/mail SEND Alex hi",
            "/clash a:b -silent",
            "/clash sub -silent",
            "/clash sub arguments"
    })
    void aLineThatImperatRunsIsNotRed(String line) {
        assertFalse(imperat.execute(imperat.wrapSender(player), line.substring(1)).hasFailed(), "Imperat runs " + line);

        assertAccepted(client(), line);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
            "/kit minecraft:stone                  | give minecraft:stone null null false",
            "/kit -s a:b -amount 5 \"@e[limit=1, x=0]\" | give a:b @e[limit=1, x=0] 5 true",
            "/kit -a=5 * ~                         | give * ~ 5 false",
            "/kit Reload                           | reload",
            "/kit reload @p                        | give reload @p null false",
            "/kit debug                            | debug",
            "/kits edit ünï                        | edit ünï"
    })
    void theServerRunsTheLineAsItIs(String line, String call) {
        grant("kit.edit");
        run(player, line);
        assertEquals(call, kit.lastCall);
    }

    /** Imperat answers such a line itself: with the reason, or because an overload takes the word as an argument. */
    @Test
    void theServerHandsOverALineWithADeniedSubcommand() {
        assertTrue(serverAccepts(player, "/kit edit"));
        assertFalse(client().usageAfter("kit").contains("edit"));

        grant("kit.edit");
        assertTrue(client().usageAfter("kit").contains("edit"));
        assertTrue(serverAccepts(player, "/kit edit starter"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '^', value = {
            "/kit m                      | /kit minecraft:stone, /kit minecraft:stick",
            "/kit minecraft:st           | /kit minecraft:stone, /kit minecraft:stick",
            "/kit r                      | /kit reload, /kit rl",
            "/kit stone                  | ^^",
            "/kit minecraft:stone @      | /kit minecraft:stone @p",
            "/kit minecraft:stone S      | /kit minecraft:stone Steve",
            "/kit a:b -a ~               | /kit a:b -a 16, /kit a:b -a 64",
            "/kit a:b -a 1               | /kit a:b -a 16",
            "/kit a:b -a=                | /kit a:b -a=16, /kit a:b -a=64",
            "/kit a:b @p -s              | /kit a:b @p -silent",
            "/kit -a 16 mine             | /kit -a 16 minecraft:stone, /kit -a 16 minecraft:stick",
            "/kit a:b -s @p -am          | /kit a:b -s @p -amount",
            "/menu ~                     | /menu open",
            "/menu o                     | /menu open",
            "/menu O                     | /menu open",
            "/menu d                     | ^^",
            "/vault ~                    | /vault Alex, /vault Steve",
            "/mail send ~                | /mail send Alex, /mail send Steve, /mail send -urgent, /mail send -color",
            "/mail send S                | /mail send Steve",
            "/mail send @p goo           | /mail send @p good day, /mail send @p good night",
            "/mail send @p -color ~      | /mail send @p -color red, /mail send @p -color blue"
    })
    void completionsReplaceTheRightPart(String typed, String expected) {
        grant("vault.use");
        assertEquals(expected.isEmpty() ? Set.of() : Set.of(expected.split(", ")), completions(typed.replace("~", "")));
    }

    /** A client may ask for completions of 32,500 characters. The time limit is far above what a slow machine needs. */
    @ParameterizedTest
    @ValueSource(strings = {
            "/mail send -", "/mail send a", "/mail send -urgent", "/mail send -color", "/mail send \"", "/mail send '\"", "/mail send \"a b\"",
            "/kit a", "/kit -", "/kit -silent", "/kit \""
    })
    void aVeryLongLineIsCompletedInTime(String start) {
        String word = start.substring(start.lastIndexOf(' '));
        String line = start + word.repeat((32_000 - start.length()) / word.length());

        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> completions(line + " good n"));
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> completions(line));
    }

    protected final Set<String> completions(String line) {
        return Set.copyOf(client().complete(line));
    }

    /** Both overloads are behind one node, which the first of them must not take away. */
    @Test
    void aDeniedOverloadDoesNotHideThePermittedOne() {
        assertEquals(List.of("arguments"), client().usageAfter("vault"));

        grant("vault.use");
        assertEquals(List.of("owner"), client().usageAfter("vault"));
        assertAccepted(client(), "/vault @p");

        grant("vault.admin");
        assertEquals(List.of("key"), client().usageAfter("vault"));
        assertAccepted(client(), "/vault 5");
    }

    @Test
    void theClientShowsTheSubcommandsAndOneArgument() {
        assertEquals(Set.of("item", "reload", "rl"), usageAfter("kit"));
        assertEquals(Set.of("arguments"), usageAfter("kit", "reload"));
        assertEquals(Set.of("open", "arguments"), usageAfter("menu"));
        assertEquals(Set.of(), usageAfter("menu", "open"));
        assertEquals(Set.of("to"), usageAfter("mail", "send"));
        assertEquals(Set.of("arguments", "sub"), usageAfter("clash"));
    }

    /** Random lines of the test commands, half of them made of what Imperat suggests and thus mostly right. */
    @Test
    void theClientAgreesWithImperatOnEveryTestCommand() {
        imperat.config().registerArgType(QuadCoord.class, new QuadCoordArgumentType());
        List.of(new EitherCoordCmd(), new FlagBrigadierCmd(), new FlagCollisionBrigadierCmd(), new FlagNamedLiteralsCmd(),
                new FlagNodeNamesCmd(), new GreedyAliasBrigadierCmd(), new GreedyWithSwitchBrigadierCmd(), new LocationCmd(),
                new MessageBrigadierCmd(), new MessageSelectorBrigadierCmd(), new MultiTokenBrigadierCmd(),
                new OptionalDuplicationCmd(), new OverloadPermissionCmd(), new PermissionBrigadierCmd(),
                new RealMessageBrigadierCmd(), new SameNameDifferentTypeCmd(), new SameNamedOverloadsCmd(),
                new SwitchAndFlagCmd(), new TellCmd(), new TestCmd()).forEach(imperat::registerCommand);
        grant("overload.three", "samename.bool", "itsmyconfig.admin", "itsmyconfig.message", "same.state", "kit.edit", "vault.use");
        imperat.config().setThrowablePrinter(error -> {
        });
        var client = client();
        var source = imperat.wrapSender(player);
        var random = new Random(1);

        int accepted = 0;
        int completed = 0;
        for (var command : imperat.getRegisteredCommands()) {
            assertReadable(tree().getChild(command.getName()), command.getName());
            for (int i = 0; i < 150; i++) {
                String line = "/" + command.getName();
                for (int words = random.nextInt(6); words > 0; words--) {
                    line += " " + word(line, random);
                }
                if (!imperat.execute(source, line.substring(1)).hasFailed()) {
                    accepted++;
                    assertAccepted(client, line);
                }
                String typed = line.substring(0, line.length() - random.nextInt(line.length() - command.getName().length()));
                if (typed.contains(" ")) {
                    completed += assertCompletesLikeImperat(client, typed);
                }
            }
        }
        assertTrue(accepted > 900, accepted + " lines accepted");
        assertTrue(completed > 900, completed + " lines completed");
    }

    private String word(String line, Random random) {
        List<String> suggested = imperat.autoComplete(imperat.wrapSender(player), line.substring(1) + " ").join();
        String word = suggested.isEmpty() || random.nextBoolean()
                              ? WORDS.get(random.nextInt(WORDS.size()))
                              : suggested.get(random.nextInt(suggested.size()));
        return random.nextInt(10) == 0 ? word.toUpperCase(Locale.ROOT) : word;
    }

    private void assertAccepted(LegacyClient client, String line) {
        assertTrue(client.accepts(line), "client: " + line);
        assertTrue(serverAccepts(player, line), "server: " + line);
    }

    /** Greedy text can have more completions than Imperat has for the word under the cursor. They continue the line. */
    private int assertCompletesLikeImperat(LegacyClient client, String typed) {
        String kept = typed.substring(0, typed.lastIndexOf(' ') + 1);
        Set<String> expected = imperat.autoComplete(imperat.wrapSender(player), typed.substring(1)).join().stream()
                                       .map(kept::concat)
                                       .filter(line -> !line.equals(typed))
                                       .collect(Collectors.toSet());
        Set<String> completed = new HashSet<>(client.complete(typed));
        assertTrue(completed.containsAll(expected), typed + " should have " + expected + " but has " + completed);

        completed.removeAll(expected);
        completed.forEach(line -> assertTrue(line.regionMatches(true, 0, typed, 0, typed.length()), typed + " became " + line));
        return expected.isEmpty() ? 0 : 1;
    }

    private Set<String> usageAfter(String... path) {
        return client().usageAfter(path).stream().collect(Collectors.toSet());
    }
}
