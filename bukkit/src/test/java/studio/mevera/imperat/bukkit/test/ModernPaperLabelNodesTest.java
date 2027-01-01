package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import io.papermc.paper.command.brigadier.CommandRegistrationFlag;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.configuration.PluginMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Secret;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/** What a player is sent under every label of a command, when {@code send-namespaced} in spigot.yml is on and off. */
class ModernPaperLabelNodesTest {

    private static final String NAMESPACE = "testimperatplugin:";

    @RootCommand({"hid", "h"})
    public static class HiddenSubcommands {
        @Execute
        public void run(BukkitCommandSource source) {
        }

        @SubCommand("open")
        public void open(BukkitCommandSource source) {
        }

        @SubCommand("staff")
        @Permission("hid.staff")
        public void staff(BukkitCommandSource source) {
        }

        @SubCommand("backdoor")
        @Secret
        public void backdoor(BukkitCommandSource source) {
        }
    }

    /** {@code PaperCommands} of Paper 1.20.6 to 1.21.3: every other label redirects to the one with the namespace. */
    private static final class RedirectingRegistrar extends PaperCommandsMock {

        private final RootCommandNode<CommandSourceStack> root = new RootCommandNode<>();

        @Override
        public @NotNull Set<String> register(
                @NotNull PluginMeta plugin,
                @NotNull LiteralCommandNode<CommandSourceStack> node,
                @Nullable String description,
                @NotNull Collection<String> aliases
        ) {
            return registerWithFlags(plugin, node, description, aliases, Set.of());
        }

        @Override
        @SuppressWarnings("deprecation")
        public @NotNull Set<String> registerWithFlags(
                @NotNull PluginMeta plugin,
                @NotNull LiteralCommandNode<CommandSourceStack> node,
                @Nullable String description,
                @NotNull Collection<String> aliases,
                @NotNull Set<CommandRegistrationFlag> flags
        ) {
            boolean flatten = flags.contains(CommandRegistrationFlag.FLATTEN_ALIASES);
            var namespaced = label(plugin.namespace() + ":" + node.getLiteral(), node, true);
            root.addChild(namespaced);
            root.addChild(label(node.getLiteral(), namespaced, flatten));
            for (String alias : aliases) {
                root.addChild(label(alias, namespaced, flatten));
                root.addChild(label(plugin.namespace() + ":" + alias, namespaced, flatten));
            }
            return Set.of();
        }

        private static LiteralCommandNode<CommandSourceStack> label(
                String label,
                LiteralCommandNode<CommandSourceStack> command,
                boolean withChildren
        ) {
            var builder = LiteralArgumentBuilder.<CommandSourceStack>literal(label)
                                  .executes(command.getCommand())
                                  .requires(command.getRequirement());
            if (!withChildren && !command.getChildren().isEmpty()) {
                return builder.redirect(command).build();
            }
            var node = builder.build();
            command.getChildren().forEach(node::addChild);
            return node;
        }
    }

    /** Since Paper 1.21.4 the flag does nothing and is deprecated. */
    private static final class RegistrarWithoutFlags extends PaperCommandsMock {

        private boolean registered;

        @Override
        public @NotNull Set<String> register(
                @NotNull PluginMeta plugin,
                @NotNull LiteralCommandNode<CommandSourceStack> node,
                @Nullable String description,
                @NotNull Collection<String> aliases
        ) {
            registered = true;
            return Set.of();
        }

        @Override
        public @NotNull Set<String> registerWithFlags(
                @NotNull PluginMeta plugin,
                @NotNull LiteralCommandNode<CommandSourceStack> node,
                @Nullable String description,
                @NotNull Collection<String> aliases,
                @NotNull Set<CommandRegistrationFlag> flags
        ) {
            throw new NoSuchMethodError("registerWithFlags");
        }
    }

    private String simulatedVersion;
    private TestImperatPlugin plugin;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        ServerMock server = MockBukkit.mock(new ServerMock() {
            @Override
            public String getBukkitVersion() {
                return simulatedVersion != null ? simulatedVersion : super.getBukkitVersion();
            }
        });
        plugin = MockBukkit.load(TestImperatPlugin.class);
        plugin.getImperat().registerCommand(new HiddenSubcommands());
        player = server.addPlayer("TestPlayer");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest(name = "Paper {0}, send-namespaced: {1}")
    @CsvSource({
            "1.20.6, true", "1.20.6, false",
            "1.21, true", "1.21, false",
            "1.21.1, true", "1.21.1, false",
            "1.21.3, true", "1.21.3, false"
    })
    void playersOnlyGetTheSubcommandsTheyMaySee(String paperVersion, boolean sendNamespaced) throws Exception {
        var registrar = new RedirectingRegistrar();
        registerOn(paperVersion, registrar);

        assertSentUnderEveryLabel(registrar, sendNamespaced, List.of("open"));

        player.addAttachment(plugin, "hid.staff", true);
        assertSentUnderEveryLabel(registrar, sendNamespaced, List.of("open", "staff"));
    }

    @ParameterizedTest(name = "Paper {0}")
    @ValueSource(strings = {"1.21.4", "1.21.11", "26.4"})
    void newerServersAreNotAskedForTheDeprecatedFlag(String paperVersion) throws Exception {
        var registrar = new RegistrarWithoutFlags();
        registerOn(paperVersion, registrar);

        assertTrue(registrar.registered);
    }

    private void assertSentUnderEveryLabel(RedirectingRegistrar registrar, boolean sendNamespaced, List<String> subcommands) {
        var sent = PaperTreeModel.sentTo(player, asPlayerTree(registrar.root), sendNamespaced);
        var client = BrigadierHarness.of(sent);
        List<String> labels = sendNamespaced ? List.of("hid", "h", NAMESPACE + "hid", NAMESPACE + "h") : List.of("hid", "h");

        assertEquals(Set.copyOf(labels), Set.copyOf(sent.getChildren().stream().map(CommandNode::getName).toList()));
        for (String label : labels) {
            assertNotNull(sent.getChild(label).getCommand(), label);
            assertEquals(subcommands, client.suggest(player, label + " "), label);
        }
    }

    /** The nodes only pass their source on to Imperat, which takes a player as well as Paper's source. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RootCommandNode<PlayerMock> asPlayerTree(RootCommandNode<CommandSourceStack> root) {
        return (RootCommandNode) root;
    }

    private void registerOn(String paperVersion, Commands registrar) throws Exception {
        BukkitImperat<BukkitCommandSource> imperat = plugin.getImperat();
        // Only now, because Imperat's own Version class keeps the first version it sees for all tests.
        simulatedVersion = paperVersion + "-R0.1-SNAPSHOT";
        String managerClass = "studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager";
        List<String> redefined = List.of(
                "studio.mevera.imperat.Version", managerClass, "studio.mevera.imperat.backend.modern.DataPackSender"
        );
        Class<?> manager = SimulatedServer.without(Set.of(), redefined).loadClass(managerClass);
        manager.getMethod("register", Commands.class, Command.class)
                .invoke(manager.getConstructor(BukkitImperat.class).newInstance(imperat), registrar, imperat.getCommand("hid"));
    }
}
