package studio.mevera.imperat;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.CompletableFutureArgument;
import studio.mevera.imperat.command.arguments.type.MappedArgument;
import studio.mevera.imperat.command.arguments.type.OptionalArgument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.util.TypeUtility;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Brigadier types that the author of a plugin has chosen for arguments. The config builders fill it.
 *
 * <p>They do so on servers without Brigadier as well, so this class must not refer to any class of it.</p>
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class BrigadierTypeRegistry<S extends CommandSource> {

    /**
     * @param nativeSuggestions whether the Brigadier type suggests the values
     */
    record Entry<S extends CommandSource>(BrigadierTypeFactory<S> factory, boolean nativeSuggestions) {
    }

    private final Map<Type, BrigadierTypeFactory<S>> factories = new ConcurrentHashMap<>();

    /**
     * Registers a factory in place of the one that {@code type} may have already.
     *
     * @param type the type of a value, or the class of an Imperat {@link ArgumentType}
     */
    public void register(@NotNull Type type, @NotNull BrigadierTypeFactory<S> factory) {
        factories.put(TypeUtility.primitiveToBoxed(Objects.requireNonNull(type, "type")), Objects.requireNonNull(factory, "factory"));
    }

    /**
     * What is registered for the type of {@code argument}, or else for the type that reads the input for it. An
     * {@code Either} has two of those, and no Brigadier type stands for both.
     */
    @Nullable Entry<S> find(Argument<S> argument) {
        boolean hasOwnSuggestions = argument.getSuggestionResolver() != null;
        ArgumentType<S, ?> type = argument.type();
        while (type != null) {
            BrigadierTypeFactory<S> factory = factoryFor(type);
            if (factory != null) {
                return new Entry<>(factory, factory.usesNativeSuggestions() && !hasOwnSuggestions);
            }
            hasOwnSuggestions |= type instanceof MappedArgument<S, ?, ?> mapped && mapped.hasOwnSuggestions();
            type = typeBehind(type);
        }
        return null;
    }

    private @Nullable BrigadierTypeFactory<S> factoryFor(ArgumentType<S, ?> type) {
        for (Class<?> implementation = type.getClass(); implementation != Object.class; implementation = implementation.getSuperclass()) {
            BrigadierTypeFactory<S> factory = factories.get(implementation);
            if (factory != null) {
                return factory;
            }
        }
        return factories.get(TypeUtility.primitiveToBoxed(type.type()));
    }

    /** The type that {@code type} passes its input to, if it is always the same one. */
    @SuppressWarnings("unchecked")
    private @Nullable ArgumentType<S, ?> typeBehind(ArgumentType<S, ?> type) {
        ArgumentType<?, ?> behind = null;
        if (type instanceof MappedArgument<?, ?, ?> mapped) {
            behind = mapped.getOriginalType();
        } else if (type instanceof OptionalArgument<?, ?> optional) {
            behind = optional.getValueType();
        } else if (type instanceof CompletableFutureArgument<?, ?> future) {
            behind = future.getValueType();
        }
        return (ArgumentType<S, ?>) behind;
    }
}
