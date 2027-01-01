package studio.mevera.imperat;

import net.dv8tion.jda.api.entities.User;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.tree.CommandTreeMatch;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.internal.ContextFactory;
import studio.mevera.imperat.type.UserArgument;

import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Fetches the users a received command needs before it runs. Parsing is synchronous, and JDA calls its listeners on
 * the thread that reads from Discord, which must not wait for an answer.
 *
 * <p>Which ID is read as a user is only known to the argument types, some of which hide that they ask for one. So
 * input or a default value with the ID of an unknown user is parsed once more up front, with a source that notes the
 * users the types ask for. So is the input of a command with a computed default value for a type that may read users.
 * All other commands run right away, on the thread that received them.</p>
 */
final class JdaUserLookup<S extends JdaCommandSource> {

    private static final long TIMEOUT_SECONDS = 5;

    /** An ID the way {@code UserArgument} reads it, anywhere in a text. */
    private static final Pattern ID = Pattern.compile("(?<!\\d)\\d{17,20}(?!\\d)");

    /**
     * Lookups follow each other if a type stops at the first user it does not get, such as a list. Every ID in the
     * input can need one. This is how many more there are for IDs that come from elsewhere, so that a default value
     * which names another user each time does not go on forever.
     */
    private static final int MAX_FURTHER_LOOKUPS = 5;

    /** What a {@code @Default} text becomes. It always provides that text and needs no context for it. */
    private static final Class<?> FIXED_DEFAULT = DefaultValueProvider.of("").getClass();

    private final JdaImperat<S> imperat;
    private final ContextFactory<S> trialContexts = ContextFactory.defaultFactory();

    JdaUserLookup(JdaImperat<S> imperat) {
        this.imperat = imperat;
    }

    /** Runs the execution now if every user it needs is known, and otherwise on another thread once they are. */
    void beforeRunning(CommandContext<S> context, Runnable execution) {
        run(context, execution, idsIn(context.arguments()).size() + MAX_FURTHER_LOOKUPS);
    }

    private void run(CommandContext<S> context, Runnable execution, int lookupsLeft) {
        Set<Long> missing = lookupsLeft > 0 ? missingUsers(context) : Set.of();
        if (missing.isEmpty()) {
            execution.run();
            return;
        }
        // Not on the thread that delivers the answer: JDA refuses RestAction.complete() there, which handlers may use.
        lookUp(missing, context.source())
                .thenRunAsync(() -> run(context, execution, lookupsLeft - 1))
                .exceptionally(failure -> {
                    imperat.config().getThrowablePrinter().print(failure);
                    return null;
                });
    }

    // ---------------------------------------------------------------- which users are missing

    /** Never fails: what goes wrong here goes wrong in the execution as well, which tells the error handlers. */
    private Set<Long> missingUsers(CommandContext<S> context) {
        S source = context.source();
        Command<S> command = context.command();
        try {
            // Without the permission the command stops before it reads its arguments.
            if ((hasUnknownId(source, context.arguments()) || mayHaveUnknownDefault(source, command))
                        && imperat.config().getPermissionChecker().hasPermission(source, command)) {
                return parseOnTrial(context);
            }
        } catch (Throwable reportedByTheExecution) {
            // The execution asks the permission checker again.
        }
        return Set.of();
    }

    private static boolean hasUnknownId(JdaCommandSource source, Collection<String> input) {
        return idsIn(input).stream().anyMatch(id -> !isKnown(source, id));
    }

    private static boolean isKnown(JdaCommandSource source, long id) {
        return source.findUser(id) != null || source.hasLookedUpUser(id);
    }

    private static Set<Long> idsIn(Collection<String> input) {
        Set<Long> ids = new HashSet<>();
        for (String text : input) {
            for (Matcher matcher = ID.matcher(text); matcher.find(); ) {
                try {
                    ids.add(Long.parseUnsignedLong(matcher.group()));
                } catch (NumberFormatException tooLarge) {
                    // No user has this ID.
                }
            }
        }
        return ids;
    }

    /**
     * Parses the input like the execution will, without the stages around it. Nobody hears about a failure, as the
     * execution fails in the same way. A context factory of the bot's own is left out because its contexts report the
     * failures of {@code CompletableFuture} arguments at once.
     */
    @SuppressWarnings("unchecked")
    private Set<Long> parseOnTrial(CommandContext<S> context) {
        var missing = new JdaCommandSource.MissingUsers();
        S source = (S) context.source().noting(missing);
        ExecutionContext<S> trial = trialContexts.createExecutionContext(
                trialContexts.createContext(
                        imperat, source, context.command(), context.getRootCommandLabelUsed(), context.arguments()),
                null,
                context.command()
        );
        try {
            CommandTreeMatch<S> match = context.command().execute(trial);
            if (match.pathway() != null) {
                trial.setDetectedPathway(match.pathway());
                trial.setLastUsedCommand(match.command());
                trial.setTreeMatch(match);
                trial.parse(match.parsedNodes()); // for the default values
            }
        } catch (Throwable reportedByTheExecution) {
            // Whatever was asked for until then is still worth a lookup.
        }
        return missing.ids();
    }

    /** Whether an argument of the command or its subcommands may take an unknown user that is not in the input. */
    private boolean mayHaveUnknownDefault(S source, Command<S> command) {
        for (CommandPathway<S> pathway : command.getDedicatedPathways()) {
            for (Argument<S> argument : pathway.getArguments()) {
                if (!argument.isCommand() && !argument.isFlag() && mayBeUnknownUser(source, argument, argument.type())) {
                    return true;
                }
            }
            for (FlagArgument<S> flag : pathway.getFlagExtractor().getRegisteredFlags()) {
                if (!flag.isSwitch() && mayBeUnknownUser(source, flag, flag.flagData().inputType())) {
                    return true;
                }
            }
        }
        return command.getSubCommands().stream().anyMatch(subCommand -> mayHaveUnknownDefault(source, subCommand));
    }

    private boolean mayBeUnknownUser(S source, Argument<S> argument, @Nullable ArgumentType<S, ?> type) {
        DefaultValueProvider defaultValue = argument.getDefaultValueSupplier();
        if (defaultValue.isEmpty()) {
            return false;
        }
        if (defaultValue.getClass() == FIXED_DEFAULT) {
            String text = defaultValue.provide(null, argument);
            return text != null && hasUnknownId(source, Set.of(text));
        }
        // Any other provider may do work or count its calls, so only the trial asks it.
        return mayReadUser(type);
    }

    /** Whether the type reads users, or is made of or is a type of the bot's own, which may do so without telling. */
    private boolean mayReadUser(@Nullable ArgumentType<S, ?> type) {
        if (type == null) {
            return true;
        }
        ArgumentType<S, ?> reader = type.unmapped();
        return reader instanceof UserArgument
                       || !isImperatType(reader)
                       || componentsOf(reader.type()).anyMatch(
                               component -> mayReadUser(imperat.config().getArgumentType(component)));
    }

    private static boolean isImperatType(ArgumentType<?, ?> type) {
        String typePackage = type.getClass().getPackageName();
        return typePackage.startsWith(ArgumentType.class.getPackageName())
                       || typePackage.equals(UserArgument.class.getPackageName());
    }

    /** The types of the values that a value of the type is made of, such as both of an {@code Either<User, Role>}. */
    private static Stream<Type> componentsOf(Type type) {
        if (type instanceof ParameterizedType parameterized) {
            return Arrays.stream(parameterized.getActualTypeArguments());
        }
        if (type instanceof GenericArrayType array) {
            return Stream.of(array.getGenericComponentType());
        }
        return type instanceof Class<?> raw && raw.isArray() ? Stream.of(raw.getComponentType()) : Stream.empty();
    }

    // ---------------------------------------------------------------- asking Discord

    private CompletableFuture<Void> lookUp(Set<Long> ids, JdaCommandSource source) {
        return CompletableFuture.allOf(ids.stream()
                                               .map(id -> retrieve(id).thenAccept(user -> source.addLookedUpUser(id, user)))
                                               .toArray(CompletableFuture[]::new));
    }

    /** @return the user, or {@code null} if Discord has no such user or does not answer in time; never fails */
    private CompletableFuture<User> retrieve(long id) {
        CompletableFuture<User> request;
        try {
            request = imperat.getPlatform().retrieveUserById(id).submit();
        } catch (RuntimeException notSent) {
            return CompletableFuture.completedFuture(null);
        }
        return request.copy().orTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).handle((user, failure) -> {
            if (failure != null) {
                request.cancel(true); // JDA need not send it anymore
            }
            return user;
        });
    }
}
