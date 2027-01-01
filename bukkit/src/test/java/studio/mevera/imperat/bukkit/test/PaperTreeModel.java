package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Paper makes of the commands it is given. Minecraft 26.4 no longer parses with the registered nodes, but with a
 * copy that {@code net.minecraft.commands.CommandBox.NodeConverter} makes of each label when it is registered. What a
 * player may use is copied once more for the packet, on every version.
 *
 * <p>Neither copy looks a redirect up at the end. Both bind it to whatever copy of its target exists at that moment, and
 * both copy a node with several parents once for each of them.</p>
 */
final class PaperTreeModel {

    private static final String NAMESPACE = "plugin:";
    /** Every node that runs something gets this one on the way to a player. */
    private static final Command<PlayerMock> SENT_COMMAND = context -> 0;

    private final RootCommandNode<PlayerMock> registered = new RootCommandNode<>();
    private final RootCommandNode<PlayerMock> converted = new RootCommandNode<>();
    /** The latest copy of every registered node. It is kept from one label to the next. */
    private final Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> latestCopies = new IdentityHashMap<>();
    private final List<CommandNode<PlayerMock>> postponed = new ArrayList<>();

    PaperTreeModel() {
        latestCopies.put(registered, converted);
    }

    /** {@code PaperCommands.registerWithFlagsInternal}: the namespaced copy of the command comes before the command. */
    void register(LiteralCommandNode<PlayerMock> command, String... aliases) {
        LiteralCommandNode<PlayerMock> namespaced = relabelled(NAMESPACE + command.getLiteral(), command);
        unregister(namespaced.getLiteral());
        addLabel(namespaced);
        unregister(command.getLiteral());
        addLabel(command);
        for (String alias : aliases) {
            for (String label : List.of(alias, NAMESPACE + alias)) {
                if (registered.getChild(label) == null) {
                    addLabel(relabelled(label, namespaced));
                }
            }
        }
    }

    /** {@code UpstreamRootNode.removeCommand} for one label. */
    void unregister(String label) {
        CommandNode<PlayerMock> existing = registered.getChild(label);
        if (existing != null) {
            registered.getChildren().removeIf(child -> child == existing);
            converted.getChildren().removeIf(child -> child.getName().equals(label));
            forgetCopies(existing);
        }
    }

    List<String> labels() {
        return registered.getChildren().stream().map(CommandNode::getName).toList();
    }

    /** What the server parses with up to Minecraft 26.3. */
    RootCommandNode<PlayerMock> registeredTree() {
        return registered;
    }

    /** What the server parses with on Minecraft 26.4. */
    RootCommandNode<PlayerMock> convertedTree() {
        return converted;
    }

    /** {@code PaperBrigadier.copyLiteral}: another label with the same children. */
    private static LiteralCommandNode<PlayerMock> relabelled(String label, LiteralCommandNode<PlayerMock> command) {
        var copy = new LiteralCommandNode<>(
                label, command.getCommand(), command.getRequirement(),
                command.getRedirect(), command.getRedirectModifier(), command.isFork()
        );
        command.getChildren().forEach(copy::addChild);
        return copy;
    }

    /** {@code UpstreamRootNode.addChild} and {@code NodeConverter.convertSubtree}. */
    private void addLabel(LiteralCommandNode<PlayerMock> label) {
        registered.addChild(label);
        postponed.clear();
        discover(label);
        postponed.forEach(this::copyPostponed);
        postponed.clear();
        linkCopies(label);
        converted.addChild(latestCopies.get(label));
    }

    private void discover(CommandNode<PlayerMock> node) {
        node.getChildren().forEach(this::discover);
        if (node.getRedirect() != null && !latestCopies.containsKey(node.getRedirect())) {
            postponed.add(node);
        } else {
            copy(node);
        }
    }

    private void copyPostponed(CommandNode<PlayerMock> node) {
        if (!latestCopies.containsKey(node.getRedirect())) {
            throw new UnsupportedOperationException("Double redirect or hidden subtree detected");
        }
        copy(node);
    }

    private void copy(CommandNode<PlayerMock> node) {
        ArgumentBuilder<PlayerMock, ?> builder = node.createBuilder();
        if (node.getRedirect() != null) {
            builder.redirect(latestCopies.get(node.getRedirect()));
        }
        latestCopies.put(node, builder.build());
    }

    private void linkCopies(CommandNode<PlayerMock> node) {
        for (CommandNode<PlayerMock> child : node.getChildren()) {
            latestCopies.get(node).addChild(latestCopies.get(child));
        }
        node.getChildren().forEach(this::linkCopies);
    }

    private void forgetCopies(CommandNode<PlayerMock> node) {
        if (latestCopies.remove(node) != null) {
            node.getChildren().forEach(this::forgetCopies);
        }
    }

    /**
     * {@code fillUsableCommands}, followed by the packet: every custom argument type arrives as a plain string.
     *
     * @param tree       {@link #registeredTree()} up to Minecraft 26.3, {@link #convertedTree()} on 26.4
     * @param namespaced Paper's {@code send-namespaced} setting
     */
    static RootCommandNode<PlayerMock> sentTo(PlayerMock player, RootCommandNode<PlayerMock> tree, boolean namespaced) {
        var root = new RootCommandNode<PlayerMock>();
        Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> copies = new HashMap<>();
        copies.put(tree, root);
        fillUsable(tree, root, player, copies, new IdentityHashMap<>(), namespaced);
        return root;
    }

    @SuppressWarnings("unchecked")
    private static void fillUsable(
            CommandNode<PlayerMock> source,
            CommandNode<PlayerMock> target,
            PlayerMock player,
            Map<CommandNode<PlayerMock>, CommandNode<PlayerMock>> copies,
            Map<ArgumentType<?>, ArgumentType<?>> clientTypes,
            boolean namespaced
    ) {
        for (CommandNode<PlayerMock> child : source.getChildren()) {
            if ((!namespaced && child.getName().contains(":")) || !child.canUse(player)) {
                continue;
            }
            ArgumentBuilder<PlayerMock, ?> builder;
            if (child.getRedirect() != null && !copies.containsKey(child.getRedirect())) {
                // Paper turns a redirect to a node the player does not have into a literal with the children of that node.
                builder = LiteralArgumentBuilder.literal(child.getName());
                child.getRedirect().getChildren().forEach(builder::then);
            } else {
                if (child instanceof ArgumentCommandNode<PlayerMock, ?> argument) {
                    var type = clientTypes.computeIfAbsent(argument.getType(), BrigadierHarness::clientType);
                    builder = RequiredArgumentBuilder.<PlayerMock, Object>argument(child.getName(), (ArgumentType<Object>) type)
                                      .suggests(argument.getCustomSuggestions());
                } else {
                    builder = LiteralArgumentBuilder.literal(child.getName());
                }
                if (child.getRedirect() != null) {
                    builder.redirect(copies.get(child.getRedirect()));
                }
            }
            builder.executes(child.getCommand() == null ? null : SENT_COMMAND);
            CommandNode<PlayerMock> copy = builder.build();
            copies.put(child, copy);
            target.addChild(copy);
            fillUsable(child, copy, player, copies, clientTypes, namespaced);
        }
    }
}
