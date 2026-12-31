package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.entity.Player;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.backend.capability.impl.CommodoreRegistration;
import studio.mevera.imperat.backend.modern.BukkitBrigadierManager;
import studio.mevera.imperat.commodore.Commodore;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** The backend for Spigot 1.13 to 1.18, where the tree is only for the client and the command map runs the commands. */
class CommodoreClientTreeTest extends LegacyClientTreeTest {

    private final RootCommandNode<PlayerMock> tree = new RootCommandNode<>();
    private CommandMap previousCommandMap;

    @Override
    protected BukkitImperat<BukkitCommandSource> start(ServerMock server) {
        previousCommandMap = BukkitUtil.COMMAND_MAP;
        BukkitUtil.COMMAND_MAP = new SimpleCommandMap(server, new HashMap<>());
        BukkitImperat<BukkitCommandSource> imperat = BukkitImperat.builder(MockBukkit.createMockPlugin("Shop")).build();

        // Without initialize(), which looks for the classes of a real server.
        var registration = new CommodoreRegistration<BukkitCommandSource>();
        set(CommodoreRegistration.class, registration, "owner", imperat);
        set(CommodoreRegistration.class, registration, "plugin", imperat.getPlatform());
        set(CommodoreRegistration.class, registration, "adventureProvider", imperat.backend().adventureProvider());
        set(CommodoreRegistration.class, registration, "commodore", new NodesByReflection());
        set(CommodoreRegistration.class, registration, "brigadierManager", new BukkitBrigadierManager<>(imperat));
        set(CommodoreRegistration.class, registration, "mapper", imperat.config().sourceMapper());
        set(BukkitImperat.class, imperat, "backend", registration);
        return imperat;
    }

    private static void set(Class<?> owner, Object target, String name, Object value) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Override
    protected void stop() {
        BukkitUtil.COMMAND_MAP = previousCommandMap;
    }

    @Override
    protected RootCommandNode<PlayerMock> tree() {
        return tree;
    }

    @Override
    protected boolean serverAccepts(PlayerMock player, String line) {
        return BukkitUtil.COMMAND_MAP.getCommand(line.substring(1).split(" ")[0]) != null;
    }

    @Override
    protected void run(PlayerMock player, String line) {
        BukkitUtil.COMMAND_MAP.dispatch(player, line.substring(1));
    }

    /**
     * What Commodore does to a tree before it adds it to the server's dispatcher. Every label gets a tree of its own
     * here, as in pull request 66. Before that, {@code ReflectionCommodore} redirects an alias to the command's name.
     */
    private final class NodesByReflection implements Commodore<Command> {

        @Override
        @SuppressWarnings("unchecked")
        public void register(Command command, LiteralCommandNode<?> node, Predicate<? super Player> permissionTest) {
            prepare(node);
            var original = (LiteralCommandNode<PlayerMock>) node;
            Stream.concat(Stream.of(command.getName()), command.getAliases().stream()).forEach(label -> {
                var renamed = new LiteralCommandNode<>(label, original.getCommand(), original.getRequirement(), null, null, false);
                original.getChildren().forEach(child -> renamed.addChild(copy(child)));
                tree.addChild(renamed);
            });
        }

        private void prepare(CommandNode<?> node) {
            com.mojang.brigadier.Command<?> executable = context -> 1;
            set(CommandNode.class, node, "command", executable);
            if (node instanceof ArgumentCommandNode<?, ?>) {
                set(ArgumentCommandNode.class, node, "customSuggestions", completionsOfBukkit());
            }
            node.getChildren().forEach(this::prepare);
        }

        /** {@code BukkitCommandWrapper#getSuggestions}, which completes a word and leaves the rest of the line alone. */
        private static SuggestionProvider<PlayerMock> completionsOfBukkit() {
            return (context, builder) -> {
                String line = builder.getInput();
                var word = builder.createOffset(line.lastIndexOf(' ') + 1);
                BukkitUtil.COMMAND_MAP.tabComplete(context.getSource(), line.substring(1)).forEach(word::suggest);
                return word.buildFuture();
            };
        }

        private static CommandNode<PlayerMock> copy(CommandNode<PlayerMock> node) {
            CommandNode<PlayerMock> copy = node.createBuilder().build();
            node.getChildren().forEach(child -> copy.addChild(copy(child)));
            return copy;
        }

        @Override
        public void register(LiteralCommandNode<?> node) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommandSender wrapNMSCommandSource(Object source) {
            throw new UnsupportedOperationException();
        }
    }
}
