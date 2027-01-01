package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;

import java.util.concurrent.CompletableFuture;

/** Builds the trees that describe commands to the players. They do not read any input on the proxy. */
final class VelocityBrigadierManager<S extends VelocityCommandSource> extends BaseBrigadierManager<S> {

    private final VelocityImperat<?, S> imperat;

    VelocityBrigadierManager(VelocityImperat<?, S> imperat, BrigadierTypeRegistry<S> registeredTypes) {
        super(imperat, registeredTypes);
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

    /**
     * Completes everything that is typed behind the label of {@code command}.
     *
     * <p>Completions of greedy text as a whole start before the word under the cursor. Only the clients of players since
     * Minecraft 1.13 are told where. The console of Velocity and older clients put every completion in place of the last
     * word, so they only get those for this word.</p>
     */
    SuggestionProvider<CommandSource> suggestionsFor(Command<S> command) {
        SuggestionProvider<CommandSource> wordsAndTexts = createRestOfLineSuggestionProvider(command);
        return (context, builder) -> knowsWhereCompletionsStart(context.getSource())
                                             ? wordsAndTexts.getSuggestions(context, builder)
                                             : completeWord(context, builder);
    }

    private static boolean knowsWhereCompletionsStart(CommandSource source) {
        return source instanceof Player player && player.getProtocolVersion().compareTo(ProtocolVersion.MINECRAFT_1_13) >= 0;
    }

    private CompletableFuture<Suggestions> completeWord(CommandContext<CommandSource> context, SuggestionsBuilder arguments) {
        SuggestionsBuilder word = arguments.createOffset(arguments.getInput().lastIndexOf(' ') + 1);
        String line = InternalVelocityCommand.labelOf(context) + " " + arguments.getRemaining();
        return imperat.autoComplete(wrapCommandSource(context.getSource()), line).thenApply(completions -> {
            completions.stream().filter(completion -> completion != null && !completion.isEmpty()).forEach(word::suggest);
            return word.build();
        });
    }
}
