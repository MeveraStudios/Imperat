package studio.mevera.imperat.backend.modern.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiFunction;
import java.util.function.Supplier;

/** {@link PaperArgumentType#identity} whose native type is created when it is needed for the first time. */
final class DeferredPaperArgumentType<T> implements PaperArgumentType<T, T> {

    private final Supplier<ArgumentType<T>> factory;
    private @Nullable ArgumentType<T> nativeType;

    DeferredPaperArgumentType(@NotNull Supplier<ArgumentType<T>> factory) {
        this.factory = factory;
    }

    /** Always the same instance: Paper's types do not define equality, and overloads may share a node of equal types. */
    @Override
    public synchronized @NotNull ArgumentType<T> nativeType() {
        if (nativeType == null) {
            nativeType = factory.get();
        }
        return nativeType;
    }

    @Override
    public @NotNull BiFunction<T, CommandSourceStack, T> resolver() {
        return (parsed, stack) -> parsed;
    }
}
