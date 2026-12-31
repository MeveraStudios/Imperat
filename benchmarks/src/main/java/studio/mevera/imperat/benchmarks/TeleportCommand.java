package studio.mevera.imperat.benchmarks;

import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;

/**
 * A command with three overloads. The handlers only store what they received, for the setup to check.
 */
@RootCommand("teleport")
public final class TeleportCommand {

    String overload;
    String player;
    String destination;

    @Execute
    public void toCoordinates(BenchmarkSource source, @Named("x") int x, @Named("y") int y, @Named("z") int z) {
        this.overload = "x y z";
    }

    @Execute
    public void toSpawn(BenchmarkSource source, @Named("player") String player) {
        this.overload = "player";
        this.player = player;
    }

    @Execute
    public void toPlayer(BenchmarkSource source, @Named("player") String player, @Named("destination") String destination) {
        this.overload = "player destination";
        this.player = player;
        this.destination = destination;
    }
}
