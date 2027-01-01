package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;

/**
 * Creates the Brigadier type that describes an argument to the players' clients. It is registered with the
 * {@code brigadierType} method of the config builder:
 *
 * <pre>{@code
 * BukkitImperat.builder(plugin)
 *         .argType(Percent.class, new PercentArgument())
 *         .brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100))
 *         .build();
 * }</pre>
 *
 * <p>A client uses the type to color the value, to mark a wrong one in red, and to find out where the value ends. Imperat
 * still reads the value itself, with the argument type it has for it, so a player can send a value that is red.
 * The type is therefore no check of what the player may enter.</p>
 *
 * <p>The types of Brigadier, such as {@code integer()} or {@code word()}, read one word. If a value has several, each of
 * them gets such a type. A type of Minecraft, such as a block position, has to read the whole value. Imperat's type has to
 * tell how many words that are, with {@code getNumberOfParametersToConsume}: without that it counts as one word.</p>
 *
 * @param <S> the command source type
 * @since 4.5.0
 */
@FunctionalInterface
public interface BrigadierTypeFactory<S extends CommandSource> {

    /**
     * Creates the type for {@code argument}. Imperat may call this again for the same argument, for example when the server
     * reloads its data.
     *
     * @param argument the argument, whose name or annotations may make a difference
     * @return the type to send to the clients
     */
    @NotNull ArgumentType<?> create(@NotNull Argument<S> argument);

    /**
     * Whether the Brigadier type suggests the values in place of Imperat, see {@link #withNativeSuggestions}.
     *
     * @return {@code false} by default
     */
    default boolean usesNativeSuggestions() {
        return false;
    }

    /**
     * Without this, a Brigadier type does not change what is suggested for an argument. With it, the suggestions are those of
     * the type, such as the selectors and their options for an entity:
     *
     * <pre>{@code
     * .brigadierType(Targets.class, BrigadierTypeFactory.withNativeSuggestions(argument -> ArgumentTypes.entities()))
     * }</pre>
     *
     * <p>Suggestions that are set for a single argument, for example with {@code @Suggest}, still come first, and so do
     * those of a type that was derived with {@code map} from the registered one. Velocity completes every line itself, so
     * this makes no difference there.</p>
     *
     * @param factory creates the type
     * @param <S>     the command source type
     * @return a factory for the same types
     */
    static <S extends CommandSource> @NotNull BrigadierTypeFactory<S> withNativeSuggestions(@NotNull BrigadierTypeFactory<S> factory) {
        return new BrigadierTypeFactory<>() {
            @Override
            public @NotNull ArgumentType<?> create(@NotNull Argument<S> argument) {
                return factory.create(argument);
            }

            @Override
            public boolean usesNativeSuggestions() {
                return true;
            }
        };
    }
}
