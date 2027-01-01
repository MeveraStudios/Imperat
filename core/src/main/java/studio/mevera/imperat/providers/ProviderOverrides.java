package studio.mevera.imperat.providers;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

/**
 * Which of its asynchronous methods a provider implements itself. Those it inherits only run the blocking ones on
 * the suggestion executor.
 *
 * @param strings     whether it overrides {@link SuggestionProvider#provideAsynchronously}
 * @param suggestions whether it overrides {@link SuggestionProvider#provideSuggestionsAsynchronously}
 * @since 4.5.0
 */
@ApiStatus.Internal
public record ProviderOverrides(boolean strings, boolean suggestions) {

    /** Computed once per class, and does not keep the class of a disabled plugin loaded. */
    private static final ClassValue<ProviderOverrides> BY_CLASS = new ClassValue<>() {
        @Override
        protected ProviderOverrides computeValue(@NotNull Class<?> providerType) {
            return new ProviderOverrides(
                    overrides(providerType, "provideAsynchronously"),
                    overrides(providerType, "provideSuggestionsAsynchronously")
            );
        }
    };

    public static ProviderOverrides of(@NotNull SuggestionProvider<?> provider) {
        return BY_CLASS.get(provider.getClass());
    }

    private static boolean overrides(Class<?> providerType, String method) {
        try {
            Class<?> declaredBy = providerType.getMethod(method, SuggestionContext.class, Argument.class).getDeclaringClass();
            return declaredBy != SuggestionProvider.class && declaredBy != TooltipSuggestionProvider.class;
        } catch (NoSuchMethodException | LinkageError uninspectable) {
            // One of its public methods names a class that is missing at runtime, e.g. that of another plugin.
            return false;
        }
    }

    /** Whether the provider may answer later, and not only on another thread. */
    public boolean answersLater() {
        return strings || suggestions;
    }
}
