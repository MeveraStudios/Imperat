package studio.mevera.imperat.backend.capability.impl;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.command.arguments.Argument;

import java.util.function.Predicate;

/**
 * Builds the trees for {@link CommodoreRegistration} out of Brigadier's own argument types.
 *
 * <p>Spigot sends the argument types of the server's tree as they are, and only knows how to write its own ones.
 * A client cannot read the packet with any other type in it, and disconnects.</p>
 *
 * <p>{@code string()} stops at characters such as {@code @} or {@code :}. The client then shows the argument in red,
 * but it still asks for completions, and the server runs the command without looking at the tree.</p>
 */
final class CommodoreBrigadierManager<S extends BukkitCommandSource> extends BaseBrigadierManager<S> {

    private final BukkitImperat<S> imperat;

    CommodoreBrigadierManager(@NotNull BukkitImperat<S> imperat) {
        super(imperat);
        this.imperat = imperat;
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
        return argument.isGreedy() ? StringArgumentType.greedyString() : StringArgumentType.string();
    }

    @Override
    protected @NotNull ArgumentType<?> flagTokenArgumentType(@NotNull Predicate<String> accepted) {
        return StringArgumentType.string();
    }

    @Override
    protected @NotNull ArgumentType<?> flagValueArgumentType() {
        return StringArgumentType.string();
    }
}
