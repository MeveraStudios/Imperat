package studio.mevera.imperat.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.ArgumentInput;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

/**
 * Completes the last token of a command line in the ways a platform can ask for it.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class CompletionBenchmark {

    /**
     * What is completed. The command name and the arguments are separate, as a platform passes them.
     */
    public enum Target {

        SUBCOMMAND_OF_2("economy", "g", List.of("give")),
        SUBCOMMAND_OF_100("wide", "sub9", numbered("sub%02d", 90, 100)),
        ARGUMENT_OF_1000("economy", "give player99", numbered("player%03d", 990, 1000)),
        FLAGS("economy", "ban steve -", List.of("-silent", "-s", "-reason", "-r"));

        private final String command;
        private final String arguments;
        private final List<String> expected;

        Target(String command, String arguments, List<String> expected) {
            this.command = command;
            this.arguments = arguments;
            this.expected = expected;
        }

        private static List<String> numbered(String format, int from, int to) {
            return IntStream.range(from, to).mapToObj(format::formatted).toList();
        }
    }

    @Param
    public Target target;

    private final BenchmarkSource source = new BenchmarkSource();
    private BenchmarkImperat imperat;
    private BenchmarkImperat imperatOnCallingThread;
    private String line;

    @Setup
    public void setUp() {
        imperat = BenchmarkImperat.create();
        imperat.registerCommands(new EconomyCommand(), new WideCommand());
        imperatOnCallingThread = BenchmarkImperat.createCompletingOnCallingThread();
        imperatOnCallingThread.registerCommands(new EconomyCommand(), new WideCommand());
        line = target.command + " " + target.arguments;

        Verification.requireSameEntries("autoComplete of '" + line + "'", target.expected, autoComplete());
        Verification.requireSameEntries("autoComplete on this thread of '" + line + "'", target.expected, autoCompleteOnCallingThread());
        Verification.requireSameEntries("tabComplete of '" + line + "'", target.expected, tabCompleteOnCallingThread());
    }

    /**
     * The public entry point. It completes on another thread, so the time includes handing the work over and back.
     */
    @Benchmark
    public List<String> autoComplete() {
        return imperat.autoComplete(source, line).join();
    }

    /**
     * The public entry point with {@code suggestionExecutor(Runnable::run)}, so there is no other thread.
     */
    @Benchmark
    public List<String> autoCompleteOnCallingThread() {
        return imperatOnCallingThread.autoComplete(source, line).join();
    }

    /**
     * The same completion without the change of threads: only the walk through the command tree.
     */
    @Benchmark
    public List<String> tabCompleteOnCallingThread() {
        Command<BenchmarkSource> command = imperat.getCommand(target.command);
        ArgumentInput input = ArgumentInput.parseAutoCompletion(target.arguments, false);
        return command.tree().tabComplete(
                imperat.config().getContextFactory().createSuggestionContext(imperat, source, command, target.command, input)
        );
    }
}
