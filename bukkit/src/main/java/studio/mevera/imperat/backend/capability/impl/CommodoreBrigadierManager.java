package studio.mevera.imperat.backend.capability.impl;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.Version;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;

import java.util.function.Predicate;

/**
 * Builds the trees for {@link CommodoreRegistration}. They only describe the commands to the players, see
 * {@link ClientCommandTree}: the server hands every line to Bukkit.
 *
 * <p>Spigot sends the argument types of the tree as they are, and only knows how to write those of Brigadier and
 * Minecraft. A client cannot read the packet with any other type in it, and disconnects.</p>
 */
final class CommodoreBrigadierManager<S extends BukkitCommandSource> extends BaseBrigadierManager<S> {

    private static final ArgumentType<?> ANY_WORD = findTypeOfAnyWord();
    /** Only marks the flags for {@link ClientCommandTree}. */
    private static final ArgumentType<?> FLAG = reader -> {
        throw new UnsupportedOperationException();
    };

    private final BukkitImperat<S> imperat;

    CommodoreBrigadierManager(@NotNull BukkitImperat<S> imperat) {
        super(imperat);
        this.imperat = imperat;
    }

    /**
     * {@code string()} stops at characters such as {@code @}, {@code :} or {@code ~}, and the client then reports an
     * error in a command that is fine. Minecraft's type for the names on a scoreboard takes a word of any characters.
     */
    private static ArgumentType<?> findTypeOfAnyWord() {
        try {
            Class<?> type = Version.isOver(1, 16, 5)
                                    ? BukkitUtil.ClassesRefUtil.mcClass("commands.arguments.ArgumentScoreholder")
                                    : BukkitUtil.ClassesRefUtil.nmsClass("ArgumentScoreholder");
            return (ArgumentType<?>) type.getConstructor(boolean.class).newInstance(true);
        } catch (ReflectiveOperationException e) {
            return StringArgumentType.string();
        }
    }

    @Override
    public @NotNull <BS> LiteralCommandNode<BS> parseCommandIntoNode(@NotNull Command<S> command, @NotNull String label) {
        return new ClientCommandTree<BS>(ANY_WORD, FLAG).describe(super.parseCommandIntoNode(command, label));
    }

    @Override
    public S wrapCommandSource(Object commandSource) {
        return imperat.wrapSender(commandSource);
    }

    @Override
    public @NotNull ArgumentType<?> getArgumentType(@NotNull Argument<S> argument) {
        return getStringArgType(argument);
    }

    @Override
    protected @NotNull ArgumentType<String> getStringArgType(@NotNull Argument<S> argument) {
        return argument.type().isGreedy(argument) ? StringArgumentType.greedyString() : super.getStringArgType(argument);
    }

    @Override
    protected @NotNull ArgumentType<?> flagTokenArgumentType(@NotNull Predicate<String> accepted) {
        return FLAG;
    }
}
