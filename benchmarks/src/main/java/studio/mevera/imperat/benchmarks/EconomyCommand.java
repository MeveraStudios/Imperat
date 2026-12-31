package studio.mevera.imperat.benchmarks;

import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.List;
import java.util.stream.IntStream;

/**
 * A small everyday command with two subcommands. The handlers only store what they received, for the setup to check.
 */
@RootCommand("economy")
public final class EconomyCommand {

    String player;
    int amount;
    boolean silent;
    String reason;

    @SubCommand("give")
    public void give(
            BenchmarkSource source,
            @Named("player") @SuggestionProvider(PlayerNames.class) String player,
            @Named("amount") int amount
    ) {
        this.player = player;
        this.amount = amount;
    }

    @SubCommand("ban")
    public void ban(
            BenchmarkSource source,
            @Named("player") String player,
            @Switch({"silent", "s"}) boolean silent,
            @Flag({"reason", "r"}) String reason
    ) {
        this.player = player;
        this.silent = silent;
        this.reason = reason;
    }

    /**
     * Suggests player000 to player999.
     */
    public static final class PlayerNames implements studio.mevera.imperat.providers.SuggestionProvider<BenchmarkSource> {

        private static final List<String> NAMES = IntStream.range(0, 1000).mapToObj("player%03d"::formatted).toList();

        @Override
        public List<String> provide(SuggestionContext<BenchmarkSource> context, Argument<BenchmarkSource> argument) {
            return NAMES;
        }
    }
}
