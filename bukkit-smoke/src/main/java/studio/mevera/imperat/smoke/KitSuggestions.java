package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.providers.TooltipSuggestionProvider;

import java.util.List;

/** Explains one of its suggestions. The other one is shown with the format of the argument. */
public final class KitSuggestions implements TooltipSuggestionProvider<BukkitCommandSource> {

    @Override
    public List<Suggestion> provideSuggestions(
            SuggestionContext<BukkitCommandSource> context, Argument<BukkitCommandSource> argument
    ) {
        return List.of(Suggestion.of("archer", "A bow and 64 arrows"), Suggestion.of("miner"));
    }
}
