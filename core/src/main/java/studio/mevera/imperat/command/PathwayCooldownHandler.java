package studio.mevera.imperat.command;

import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.cooldown.CooldownHandler;
import studio.mevera.imperat.command.cooldown.CooldownKey;
import studio.mevera.imperat.command.cooldown.CooldownRecord;
import studio.mevera.imperat.command.cooldown.CooldownStorage;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.FlagData;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The handler of {@link CommandPathway.Builder#cooldown}. It keeps the cooldown in the storage of the
 * config, or in memory while there is none.
 *
 * <p>The builder makes it before there is a config or a place in a command, so both are looked up when the
 * handler is used.</p>
 */
final class PathwayCooldownHandler<S extends CommandSource> implements CooldownHandler<S> {

    /** Every command shares the pathway of the config, and so its cooldown. */
    private static final String GLOBAL_DEFAULT_PATHWAY = "*";

    private final CooldownRecord cooldown;
    private final CooldownHandler<S> inMemory;
    private volatile @Nullable CommandPathway<S> pathway;

    PathwayCooldownHandler(CooldownRecord cooldown) {
        this.cooldown = cooldown;
        this.inMemory = CooldownHandler.createShared(cooldown);
    }

    /** Tells whose cooldown this is. Pathways that share the handler, like a shortcut, share the cooldown of the first. */
    void belongsTo(CommandPathway<S> pathway) {
        if (this.pathway == null) {
            this.pathway = pathway;
        }
    }

    @Override
    public Optional<CooldownRecord> getUsageCooldown() {
        return Optional.of(cooldown);
    }

    @Override
    public Optional<Instant> tryAcquire(S source) {
        return current().tryAcquire(source);
    }

    @Override
    public void registerExecutionMoment(S source) {
        current().registerExecutionMoment(source);
    }

    @Override
    public boolean hasCooldown(S source) {
        return current().hasCooldown(source);
    }

    @Override
    public void removeCooldown(S source) {
        current().removeCooldown(source);
    }

    @Override
    public Optional<Instant> getLastTimeExecuted(S source) {
        return current().getLastTimeExecuted(source);
    }

    private CooldownHandler<S> current() {
        CommandPathway<S> pathway = this.pathway;
        Command<S> command = pathway == null ? null : pathway.getOwningCommand();
        if (command == null || !cooldown.toDuration().isPositive()) {
            return inMemory;
        }
        CooldownStorage storage = command.imperat().config().getCooldownStorage();
        return storage == null ? inMemory : new Stored<>(storage, keyOf(pathway, command), cooldown);
    }

    /** The {@link CooldownKey#pathway()}, whose documentation promises what changes it and what does not. */
    private static <S extends CommandSource> String keyOf(CommandPathway<S> pathway, Command<S> command) {
        if (pathway.isSyntheticFallback()) {
            return GLOBAL_DEFAULT_PATHWAY;
        }
        List<String> words = new ArrayList<>();
        // The nodes above a subcommand include the arguments it is attached to, which its parents do not tell.
        for (Node<S> node = command.tree().rootNode(); node != null; node = node.getParent()) {
            words.addFirst(wordOf(node.getMainArgument()));
        }
        for (Argument<S> argument : pathway.getArguments()) {
            words.add(wordOf(argument));
        }
        // Sorted, as the flags of a pathway have no order.
        pathway.getFlagExtractor().getRegisteredFlags().stream()
                .map(flag -> wordOf(flag.flagData()))
                .sorted()
                .forEach(words::add);
        return String.join(" ", words);
    }

    /** Not {@link Argument#format()}, which is a text for the user that may be changed freely. */
    private static String wordOf(Argument<?> argument) {
        if (argument.isCommand()) {
            return argument.getName();
        }
        String declaration = argument.getName() + ":" + argument.valueType().getTypeName();
        return argument.isOptional() ? "[" + declaration + "]" : "<" + declaration + ">";
    }

    private static String wordOf(FlagData<?> flag) {
        ArgumentType<?, ?> valueType = flag.inputType();
        return "--" + flag.name() + (valueType == null ? "" : ":" + valueType.type().getTypeName());
    }

    /** Speaks to a storage, which knows when a cooldown ends instead of when it was started. */
    private record Stored<S extends CommandSource>(
            CooldownStorage storage, String pathway, CooldownRecord cooldown
    ) implements CooldownHandler<S> {

        @Override
        public Optional<CooldownRecord> getUsageCooldown() {
            return Optional.of(cooldown);
        }

        @Override
        public Optional<Instant> tryAcquire(S source) {
            return storage.tryAcquire(keyOf(source), Instant.now(), duration()).map(this::startOf);
        }

        @Override
        public void registerExecutionMoment(S source) {
            storage.start(keyOf(source), Instant.now(), duration());
        }

        @Override
        public boolean hasCooldown(S source) {
            return storage.getEnd(keyOf(source)).filter(end -> Instant.now().isBefore(end)).isPresent();
        }

        @Override
        public void removeCooldown(S source) {
            storage.remove(keyOf(source));
        }

        @Override
        public Optional<Instant> getLastTimeExecuted(S source) {
            return storage.getEnd(keyOf(source)).map(this::startOf);
        }

        private Instant startOf(Instant end) {
            return end.minus(duration());
        }

        private Duration duration() {
            return cooldown.toDuration();
        }

        private CooldownKey keyOf(S source) {
            return new CooldownKey(source.uuid(), pathway);
        }
    }
}
