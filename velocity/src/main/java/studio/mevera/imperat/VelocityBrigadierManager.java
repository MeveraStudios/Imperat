package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.CommandSource;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;

/** Builds the trees that describe commands to the players. They do not read any input on the proxy. */
final class VelocityBrigadierManager<S extends VelocityCommandSource> extends BaseBrigadierManager<S> {

    private final VelocityImperat<?, S> imperat;

    VelocityBrigadierManager(VelocityImperat<?, S> imperat) {
        super(imperat);
        this.imperat = imperat;
    }

    @Override
    public S wrapCommandSource(Object commandSource) {
        return imperat.wrapSender(commandSource);
    }

    /** Imperat decides what a number or a boolean looks like, and a client would mark anything else as an error. */
    @Override
    public @NotNull ArgumentType<?> getArgumentType(@NotNull Argument<S> parameter) {
        return getStringArgType(parameter);
    }

    /** Everything that {@code command} has for anyone, to be cut down to what one player gets by {@link PlayerCommandTree}. */
    LiteralCommandNode<CommandSource> describe(Command<S> command) {
        return createDetailedTree(command, command.getName());
    }

    /** Completes everything that is typed behind the label of {@code command}. */
    SuggestionProvider<CommandSource> suggestionsFor(Command<S> command) {
        return createRestOfLineSuggestionProvider(command);
    }
}
