package studio.mevera.imperat.benchmarks;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.context.ExecutionResult;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Executes a whole command line: parsing, permission checks, events and the handler.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class ExecutionBenchmark {

    private static final String ARGUMENTS_LINE = "economy give steve 64";
    private static final String FLAGS_LINE = "economy ban steve -silent -reason griefing";
    private static final String OVERLOAD_LINE = "teleport steve alex";

    private final BenchmarkSource source = new BenchmarkSource();
    private BenchmarkImperat imperat;
    private String lastSiblingLine;

    @Setup
    public void setUp() {
        EconomyCommand economy = new EconomyCommand();
        TeleportCommand teleport = new TeleportCommand();
        WideCommand wide = new WideCommand();

        imperat = BenchmarkImperat.create();
        imperat.registerCommands(economy, teleport, wide);

        execute(ARGUMENTS_LINE);
        Verification.requireEqual(ARGUMENTS_LINE, "steve 64", economy.player + " " + economy.amount);

        economy.player = null;
        execute(FLAGS_LINE);
        Verification.requireEqual(FLAGS_LINE, "steve true griefing", economy.player + " " + economy.silent + " " + economy.reason);

        execute(OVERLOAD_LINE);
        Verification.requireEqual(OVERLOAD_LINE, "player destination: steve alex",
                teleport.overload + ": " + teleport.player + " " + teleport.destination);

        // Reflection does not promise the order of the methods, so the tree is asked which sibling is the last one.
        List<String> siblings = siblingsOf("wide");
        Verification.requireEqual("subcommands of wide", WideCommand.SUBCOMMANDS, siblings.size());
        String last = siblings.get(siblings.size() - 1);
        lastSiblingLine = "wide " + last + " 5";
        execute(lastSiblingLine);
        Verification.requireEqual(lastSiblingLine, last + " 5", wide.subcommand + " " + wide.amount);
    }

    private void execute(String line) {
        Verification.requireSuccess(line, imperat.execute(source, line));
    }

    private List<String> siblingsOf(String command) {
        return imperat.getCommand(command).tree().rootNode().getChildren().stream()
                       .map(Node::getMainArgument)
                       .map(argument -> argument.getName())
                       .toList();
    }

    @Benchmark
    public ExecutionResult<BenchmarkSource> subcommandWithTwoArguments() {
        return imperat.execute(source, ARGUMENTS_LINE);
    }

    @Benchmark
    public ExecutionResult<BenchmarkSource> subcommandWithSwitchAndValueFlag() {
        return imperat.execute(source, FLAGS_LINE);
    }

    @Benchmark
    public ExecutionResult<BenchmarkSource> lastOf100Subcommands() {
        return imperat.execute(source, lastSiblingLine);
    }

    @Benchmark
    public ExecutionResult<BenchmarkSource> overloadedCommand() {
        return imperat.execute(source, OVERLOAD_LINE);
    }
}
