package studio.mevera.imperat.config.registries;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.events.exception.EventException;
import studio.mevera.imperat.exception.CommandExceptionHandler;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.exception.PermissionDeniedException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.permissions.PermissionHolder;
import studio.mevera.imperat.placeholders.PlaceholderDataProvider;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.responses.ResponseRegistry;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.UsageFormatting;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Stores the {@link CommandExceptionHandler}s registered for a given source
 * type. Lookup walks the throwable's superclass chain so a handler registered
 * for a base type covers its subtypes.
 *
 * @param <S> the command-source type
 */
public final class ErrorHandlerRegistry<S extends CommandSource> {

    private final Map<Class<? extends Throwable>, CommandExceptionHandler<?, S>> handlers = new HashMap<>();

    /**
     * Construct a registry pre-populated with the framework's default
     * handlers (invalid syntax, permission denied, response-driven exceptions,
     * event errors). The caller-owned {@link ResponseRegistry} is used to
     * look up their messages at handle time. Unhandled throwables
     * are surfaced via the configured unhandled-exception fallback in
     * {@code CommandErrorDispatcher} — they no longer leak raw messages to the
     * source.
     */
    public static <S extends CommandSource> ErrorHandlerRegistry<S> createDefault(@NotNull ResponseRegistry responseRegistry) {
        ErrorHandlerRegistry<S> registry = new ErrorHandlerRegistry<>();
        registry.installFrameworkDefaults(responseRegistry);
        return registry;
    }

    private static @Nullable String formatPermissionHolder(@Nullable PermissionHolder holder) {
        return switch (holder) {
            case null -> null;
            case CommandPathway<?> pathway -> pathway.formatted();
            case Command<?> command -> command.getName();
            case studio.mevera.imperat.command.arguments.Argument<?> argument -> argument.format();
            default -> holder.toString();
        };
    }

    public <T extends Throwable> void register(@NotNull Class<T> type, @NotNull CommandExceptionHandler<T, S> handler) {
        handlers.put(type, handler);
    }

    @Nullable
    @SuppressWarnings("unchecked")
    public <T extends Throwable> CommandExceptionHandler<T, S> getFor(@NotNull Class<T> type) {
        Class<?> current = type;
        while (current != null && Throwable.class.isAssignableFrom(current)) {
            CommandExceptionHandler<?, S> handler = handlers.get(current);
            if (handler != null) {
                return (CommandExceptionHandler<T, S>) handler;
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private void installFrameworkDefaults(@NotNull ResponseRegistry responseRegistry) {
        register(InvalidSyntaxException.class, (exception, ctx) -> {
            CompletableFuture<Void> sent = responseRegistry.sendResponse(ResponseKey.INVALID_SYNTAX, ctx,
                    PlaceholderDataProvider.createDefault().with("invalid_usage", exception.getInvalidUsage()));

            CommandPathway<?> closestUsage = exception.getClosestUsage();
            if (closestUsage != null) {
                String closestUsageFormat = UsageFormatting.formatClosestUsage(
                        ctx.imperatConfig().commandPrefix(),
                        ctx.getRootCommandLabelUsed(),
                        closestUsage
                );
                sent.thenRun(() -> responseRegistry.sendResponse(ResponseKey.CLOSEST_USAGE, ctx,
                        PlaceholderDataProvider.createDefault().with("closest_usage", closestUsageFormat)));
            }
        });

        register(PermissionDeniedException.class, (exception, context) -> {
            String pathwayFormatted = CommandPathway.format(exception.getLabel(), exception.getExecutingPathway());
            String deniedTarget = formatPermissionHolder(exception.getPermissionIssuer());
            boolean targetKnown = deniedTarget != null && !deniedTarget.isBlank();
            responseRegistry.sendResponse(ResponseKey.PERMISSION_DENIED, context,
                    PlaceholderDataProvider.createDefault()
                            .with("usage", pathwayFormatted)
                            .with("denied_by", targetKnown ? deniedTarget : "")
                            .with("extra_msg", targetKnown ? " (denied by " + deniedTarget + ")" : ""));
        });

        register(studio.mevera.imperat.exception.DuplicateFlagException.class, (exception, context) -> {
            responseRegistry.sendResponse(ResponseKey.DUPLICATE_FLAG, context,
                    PlaceholderDataProvider.createDefault().with("flag", exception.getFlagName()));
        });

        register(ResponseException.class, (exception, context) -> {
            var response = responseRegistry.getResponse(exception.getResponseKey());
            if (response != null) {
                response.sendContent(context, exception.getPlaceholderDataProvider());
            }
        });

        register(EventException.class, (ex, ctx) -> {
            if (ImperatDebugger.isEnabled()) {
                ImperatDebugger.debug(ex.getMessage());
            }
        });
    }
}
