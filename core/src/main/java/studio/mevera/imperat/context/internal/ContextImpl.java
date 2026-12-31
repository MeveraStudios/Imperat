package studio.mevera.imperat.context.internal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;

class ContextImpl<S extends CommandSource> implements CommandContext<S> {

    protected final Imperat<S> imperat;
    protected final ImperatConfig<S> imperatConfig;

    private final Command<S> commandUsed;
    private final S source;
    private final String label;
    private final ArgumentInput raw;
    private volatile @Nullable FutureFailures<S> latestExecution;

    public ContextImpl(Imperat<S> imperat, Command<S> commandUsed, S source, String label, ArgumentInput raw) {
        this.imperat = imperat;
        this.imperatConfig = imperat.config();
        this.commandUsed = commandUsed;
        this.source = source;
        this.label = label;
        this.raw = raw;
    }

    @Override
    public Imperat<S> imperat() {
        return imperat;
    }

    @Override
    public ImperatConfig<S> imperatConfig() {
        return imperatConfig;
    }


    @Override
    public @NotNull Command<S> command() {
        return commandUsed;
    }

    @Override
    public @NotNull S source() {
        return source;
    }

    /**
     * @return the root command entered by the {@link CommandSource}
     */
    @Override
    public @NotNull String getRootCommandLabelUsed() {
        return label;
    }

    @Override
    public @NotNull ArgumentInput arguments() {
        return raw;
    }


    /** Links the execution that starts from this context, whose errors may be handled with either context. */
    final void executedWith(FutureFailures<S> failures) {
        this.latestExecution = failures;
    }

    /** @see FutureFailures#isReported */
    boolean hasReported(Throwable error) {
        FutureFailures<S> failures = latestExecution;
        return failures != null && failures.contains(error);
    }

    public Command<S> getCommandUsed() {
        return this.commandUsed;
    }

    public S getSource() {
        return this.source;
    }

    public ArgumentInput getRaw() {
        return this.raw;
    }
}
