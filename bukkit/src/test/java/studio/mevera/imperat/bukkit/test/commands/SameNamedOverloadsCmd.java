package studio.mevera.imperat.bukkit.test.commands;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

/** Overloads that use one name for arguments of different types. */
@RootCommand("same")
public final class SameNamedOverloadsCmd {

    @SubCommand("note")
    public void toggleNote(BukkitCommandSource source, @Named("text") Boolean on) {
    }

    @SubCommand("note")
    public void addNote(BukkitCommandSource source, @Named("text") @Greedy String text) {
    }

    @SubCommand("flagged")
    public void toggleFlagged(
            BukkitCommandSource source,
            @Named("switch") Boolean on,
            @Switch("silent") boolean silent
    ) {
    }

    @SubCommand("flagged")
    public void addFlagged(
            BukkitCommandSource source,
            @Named("switch") @Greedy String text,
            @Switch("silent") boolean silent
    ) {
    }

    /** The two texts only meet once the nodes of both values are joined. */
    @SubCommand("deep")
    public void toggleDeep(BukkitCommandSource source, @Named("value") Integer value, @Named("text") Boolean on) {
    }

    @SubCommand("deep")
    public void addDeep(BukkitCommandSource source, @Named("value") Boolean value, @Named("text") @Greedy String text) {
    }

    @SubCommand("optional")
    public void toggleOptional(BukkitCommandSource source, @Named("item") String item, @Optional @Named("text") Boolean on) {
    }

    @SubCommand("optional")
    public void addOptional(
            BukkitCommandSource source,
            @Named("item") String item,
            @Named("text") Integer number,
            @Named("reason") @Greedy String reason
    ) {
    }

    /** The order decides which of them gets a number. Without one it is that of the JVM, which varies. */
    @SubCommand("taken")
    @ParseOrder(1)
    public void toggleTaken(BukkitCommandSource source, @Named("text") Boolean on) {
    }

    @SubCommand("taken")
    @ParseOrder(2)
    public void countTaken(BukkitCommandSource source, @Named("text_2") Integer count) {
    }

    @SubCommand("taken")
    @ParseOrder(3)
    public void addTaken(BukkitCommandSource source, @Named("text") @Greedy String text) {
    }

    @SubCommand("words")
    @Permission("same.number")
    public void numberWord(BukkitCommandSource source, @Named("value") @Suggest({"10", "20"}) Integer value) {
    }

    @SubCommand("words")
    @Permission("same.state")
    public void stateWord(BukkitCommandSource source, @Named("value") @Suggest({"true", "false"}) Boolean value) {
    }
}
