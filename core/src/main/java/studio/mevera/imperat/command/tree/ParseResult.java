package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.internal.ParseAttempt;

public final class ParseResult<S extends CommandSource> {

    static final int SUCCESSFUL_PARSE_SCORE = 1;
    static final int FAILED_PARSE_SCORE = 0;
    static final int UNACCEPTABLE_SCORE = -1;

    final @NotNull Argument<S> argument;
    final String input;
    final @Nullable Object parsedValue;
    final @Nullable Throwable error;
    final @Nullable ParseAttempt attempt;

    int parseScore = FAILED_PARSE_SCORE;
    private boolean named;

    private ParseResult(@NotNull Argument<S> argument, String input, @Nullable Object parsedValue, @Nullable Throwable error) {
        this(argument, input, parsedValue, error, null);
    }

    private ParseResult(
            @NotNull Argument<S> argument,
            String input,
            @Nullable Object parsedValue,
            @Nullable Throwable error,
            @Nullable ParseAttempt attempt
    ) {
        this.argument = argument;
        this.input = input;
        this.parsedValue = parsedValue;
        this.error = error;
        this.attempt = attempt;
        this.parseScore = calculateParseScore();
    }

    public static <S extends CommandSource> ParseResult<S> of(@NotNull Argument<S> node, String input, @Nullable Object parsedValue,
            @Nullable Throwable error) {
        return new ParseResult<>(node, input, parsedValue, error);
    }

    /**
     * @param attempt the call that returned the value
     * @return the result of a parse that succeeded
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public static <S extends CommandSource> ParseResult<S> parsed(@NotNull Argument<S> argument, String input, @Nullable Object parsedValue,
            @NotNull ParseAttempt attempt) {
        return new ParseResult<>(argument, input, parsedValue, null, attempt);
    }

    /**
     * The result for a value the platform supplied under the argument's name, which is therefore input
     * even when it is empty.
     *
     * @param attempt the call that returned the value, or {@code null} if no type returned one
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public static <S extends CommandSource> ParseResult<S> ofNamed(
            @NotNull Argument<S> argument,
            @NotNull String input,
            @Nullable Object parsedValue,
            @Nullable Throwable error,
            @Nullable ParseAttempt attempt
    ) {
        ParseResult<S> result = new ParseResult<>(argument, input, parsedValue, error, attempt);
        result.named = true;
        return result;
    }

    public static <S extends CommandSource> ParseResult<S> unacceptableParse(@NotNull Argument<S> argument, String input,
            @NotNull Throwable error) {
        ParseResult<S> result = new ParseResult<>(argument, input, null, error);
        result.parseScore = UNACCEPTABLE_SCORE;
        return result;
    }

    public static <S extends CommandSource> ParseResult<S> failedParse(
            @NotNull Argument<S> argument,
            String input,
            @Nullable Throwable error
    ) {
        ParseResult<S> result = new ParseResult<>(argument, input, null, error);
        result.parseScore = FAILED_PARSE_SCORE;
        return result;
    }

    public @NotNull Argument<S> getArgument() {
        return argument;
    }

    public @Nullable Object getParsedValue() {
        return parsedValue;
    }

    public String getInput() {
        return input;
    }

    /**
     * @return whether the source supplied something for the argument, as opposed to leaving it out
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public boolean isInputProvided() {
        return named || input != null && !input.isEmpty();
    }

    public @Nullable Throwable getError() {
        return error;
    }

    /**
     * @return the call that returned the value, or {@code null} if no type was asked for one
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public @Nullable ParseAttempt getAttempt() {
        return attempt;
    }

    public boolean isUnAcceptableScore() {
        return parseScore == UNACCEPTABLE_SCORE;
    }

    public int getParseScore() {
        return parseScore;
    }

    private int calculateParseScore() {
        if (error != null) {
            //no match, return failure
            return FAILED_PARSE_SCORE;
        }

        return SUCCESSFUL_PARSE_SCORE;
    }

    public boolean isFailureScore() {
        return parseScore == FAILED_PARSE_SCORE;
    }
}
