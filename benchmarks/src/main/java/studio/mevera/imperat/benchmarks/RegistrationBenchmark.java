package studio.mevera.imperat.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import studio.mevera.imperat.command.Command;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

/**
 * Registers an annotated class with 100 subcommands in an Imperat that has no command yet, as a plugin does when it
 * starts.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
// One operation takes milliseconds, so the compiler needs more time than for the other benchmarks.
@Warmup(iterations = 10, time = 2)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class RegistrationBenchmark {

    private BenchmarkImperat imperat;

    @Setup(Level.Trial)
    public void verify() {
        createImperat();
        Command<BenchmarkSource> wide = classWith100Subcommands();

        List<String> expected = IntStream.range(0, WideCommand.SUBCOMMANDS).mapToObj("sub%02d"::formatted).toList();
        List<String> registered = wide.getSubCommands().stream().<String>map(Command::getName).toList();
        Verification.requireSameEntries("subcommands of wide", expected, registered);

        BenchmarkSource source = new BenchmarkSource();
        for (String subcommand : expected) {
            String line = "wide " + subcommand + " 5";
            Verification.requireSuccess(line, imperat.execute(source, line));
        }
    }

    /**
     * Creating Imperat is not measured. Doing it before every call is fine here, because a registration takes far
     * longer than reading the clock around it.
     */
    @Setup(Level.Invocation)
    public void createImperat() {
        imperat = BenchmarkImperat.create();
    }

    @Benchmark
    public Command<BenchmarkSource> classWith100Subcommands() {
        imperat.registerCommand(WideCommand.class);
        return imperat.getCommand("wide");
    }
}
