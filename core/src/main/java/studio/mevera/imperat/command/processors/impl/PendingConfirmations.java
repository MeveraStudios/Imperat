package studio.mevera.imperat.command.processors.impl;

import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.NamedArgumentInput;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** The commands that their sources were asked to confirm. Thread-safe and in memory. */
final class PendingConfirmations {

    private final Map<Invocation, Question> questions = new ConcurrentHashMap<>();
    private final Clock clock;

    PendingConfirmations(Clock clock) {
        this.clock = clock;
    }

    /**
     * Confirms the command if its source was asked about it within the time limit, which uses the confirmation up.
     * Otherwise the source counts as asked from now on.
     *
     * @return whether the command is confirmed
     */
    boolean confirm(Invocation invocation, Duration timeLimit) {
        Instant now = clock.instant();
        AtomicBoolean confirmed = new AtomicBoolean();
        questions.compute(invocation, (key, question) -> {
            if (question != null && question.isOpen(now)) {
                confirmed.set(true);
                return null;
            }
            return new Question(now, timeLimit);
        });
        // Questions are rare and short-lived, so there are never many to look through.
        questions.values().removeIf(question -> !question.isOpen(now));
        return confirmed.get();
    }

    int size() {
        return questions.size();
    }

    private record Question(Instant askedAt, Duration timeLimit) {

        boolean isOpen(Instant now) {
            // Not askedAt.plus(...), which fails for a time limit that never ends.
            return Duration.between(askedAt, now).compareTo(timeLimit) < 0;
        }
    }

    /**
     * What a source entered.
     *
     * @param arguments   the arguments without quotes
     * @param typed       the arguments as they were typed: a greedy argument takes quotes and spaces as they are
     * @param namedValues the values by argument, if the platform knows them: the line does not tell which of several
     *                    optional arguments a value is for
     */
    record Invocation(CommandPathway<?> pathway, UUID source, List<String> arguments, String typed, Map<String, String> namedValues) {

        static Invocation of(ExecutionContext<?> context) {
            ArgumentInput input = context.arguments();
            return new Invocation(
                    context.getDetectedPathway(),
                    context.source().uuid(),
                    List.copyOf(input),
                    input.textAsTyped(0, input.size()),
                    input instanceof NamedArgumentInput named ? named.values() : Map.of()
            );
        }

        /** Pathways of different commands are equal to each other if their arguments are, so they are told apart by identity. */
        @Override
        public boolean equals(Object other) {
            return other instanceof Invocation that
                           && pathway == that.pathway
                           && source.equals(that.source)
                           && arguments.equals(that.arguments)
                           && typed.equals(that.typed)
                           && namedValues.equals(that.namedValues);
        }

        @Override
        public int hashCode() {
            return 31 * source.hashCode() + typed.hashCode();
        }
    }
}
