package studio.mevera.imperat.command.tree;

import java.util.List;
import studio.mevera.imperat.util.Patterns;
import studio.mevera.imperat.context.TypedToken;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;

import java.util.Iterator;

public final class RawInputStream<S extends CommandSource> implements Iterator<String> {

    private final CommandContext<S> context;
    private final ArgumentInput immutableInput;
    private final FlagValueSpans<S> flagValueSpans;
    private int rawIndex = -1;

    private RawInputStream(CommandContext<S> context, ArgumentInput immutableInput) {
        this(context, immutableInput, new FlagValueSpans<>(context), -1);
    }


    private RawInputStream(CommandContext<S> context, ArgumentInput immutableInput, FlagValueSpans<S> flagValueSpans, int rawIndex) {
        this.immutableInput = immutableInput;
        this.flagValueSpans = flagValueSpans;
        this.rawIndex = rawIndex;
        this.context = context;
    }

    public static <S extends CommandSource> RawInputStream<S> newStream(CommandContext<S> context) {
        return new RawInputStream<>(context, context.arguments().copy());
    }

    public static <S extends CommandSource> RawInputStream<S> newStream(CommandContext<S> context, ArgumentInput input) {
        return new RawInputStream<>(context, input.copy());
    }

    public void setRawIndex(int rawIndex) {
        this.rawIndex = rawIndex;
    }

    public int getRawIndex() {
        return rawIndex;
    }

    public int size() {
        return immutableInput.size();
    }

    public int remaining() {
        return immutableInput.size() - (rawIndex + 1);
    }

    @Override
    public boolean hasNext() {
        return rawIndex + 1 < immutableInput.size();
    }

    @Override
    public String next() {
        if (!hasNext()) {
            throw new ArrayIndexOutOfBoundsException(
                    "There is no next index after current index='" + rawIndex + "', size of collection: '" + immutableInput.size() + "'");
        }
        return immutableInput.getOr(++rawIndex, null);
    }

    /** The token that was read last. */
    @Nullable String current() {
        return immutableInput.getOr(rawIndex, null);
    }

    public void backward() {
        rawIndex--;
    }

    public RawInputStream<S> copy() {
        return new RawInputStream<>(context, immutableInput, flagValueSpans, rawIndex);
    }

    public RawInputStream<S> copyAndSetAtIndex(int index) {
        return new RawInputStream<>(context, immutableInput, flagValueSpans, index);
    }

    public CommandContext<S> getContext() {
        return context;
    }

    /** A cursor over the tokens in the half-open range {@code [from, to)}, which knows how they were typed. */
    @NotNull Cursor<S> cursor(int from, int to) {
        return Cursor.of(context, immutableInput, from, to);
    }

    /** Like {@link #cursor}, for the value of the flag at {@code flagIndex}, which takes {@code count} tokens. */
    @NotNull Cursor<S> flagValueCursor(int flagIndex, int count) {
        String inline = Patterns.inlineFlagValue(immutableInput.get(flagIndex));
        if (inline == null) {
            return Cursor.flagValue(context, immutableInput, flagIndex + 1, flagIndex + 1 + count);
        }
        // The quotes of --name="value" are recorded on the token of the flag.
        TypedToken value = new TypedToken(inline, 0, inline.length(), immutableInput.quoteStyleAt(flagIndex));
        return Cursor.flagValue(context, ArgumentInput.of(inline, List.of(value)), 0, 1);
    }

    /**
     * How many tokens the flag values of this line take; shared by every copy of this stream.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public @NotNull FlagValueSpans<S> flagValueSpans() {
        return flagValueSpans;
    }
}
