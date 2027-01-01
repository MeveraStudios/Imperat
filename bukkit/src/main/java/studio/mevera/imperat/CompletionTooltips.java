package studio.mevera.imperat;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.Completion;
import net.kyori.adventure.text.Component;
import studio.mevera.imperat.command.suggestions.Suggestion;

import java.util.List;

/**
 * Completions with tooltips in Paper's event for tab completion, which older versions of Paper do not have. They cannot
 * load this class either, so {@link AsyncTabListener} must not mention its types: Bukkit inspects every listener.
 */
final class CompletionTooltips {

    private CompletionTooltips() {
    }

    /** Also {@code false} if the plugin has moved its own copy of Adventure to another package, unlike the server's. */
    static boolean areSupported() {
        try {
            Completion.class.getMethod("completion", String.class, Component.class);
            return true;
        } catch (NoSuchMethodException otherAdventure) {
            return false;
        }
    }

    static void addTo(AsyncTabCompleteEvent event, List<Suggestion> suggestions) {
        event.completions(suggestions.stream().map(CompletionTooltips::completionOf).toList());
    }

    private static Completion completionOf(Suggestion suggestion) {
        return suggestion.hasTooltip()
                       ? Completion.completion(suggestion.value(), Component.text(suggestion.tooltip()))
                       : Completion.completion(suggestion.value());
    }
}
