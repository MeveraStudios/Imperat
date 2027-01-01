package studio.mevera.imperat.smoke;

import org.bukkit.Location;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Confirm;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.context.CommandContext;

import java.util.concurrent.CompletableFuture;

/**
 * One subcommand for each kind of command that behaved differently on a real server than in the unit tests.
 * Every subcommand answers with the values it received.
 */
@RootCommand({"smoke", "smk"})
@Description("Tries out Imperat on this server")
public final class SmokeCommand {

    static final String SECRET_PERMISSION = "imperatsmoke.secret";

    private final BukkitImperat<BukkitCommandSource> imperat;
    private final Answers answers;

    SmokeCommand(BukkitImperat<BukkitCommandSource> imperat, Answers answers) {
        this.imperat = imperat;
        this.answers = answers;
    }

    @Execute
    public void backend(BukkitCommandSource source) {
        answers.answer(source, "backend " + imperat.capability());
    }

    @SubCommand({"ping", "pong"})
    public void ping(BukkitCommandSource source) {
        answers.answer(source, "ping");
    }

    @SubCommand("overload")
    public void number(BukkitCommandSource source, @Named("number") int number) {
        answers.answer(source, "overload number=" + number);
    }

    @SubCommand("overload")
    public void text(BukkitCommandSource source, @Named("text") String text) {
        answers.answer(source, "overload text=" + text);
    }

    @SubCommand("say")
    public void say(
            BukkitCommandSource source,
            @Switch("silent") boolean silent,
            @Optional @Named("message") @Greedy String message
    ) {
        answers.answer(source, "say silent=" + silent + " message=" + message);
    }

    @SubCommand("give")
    public void give(
            BukkitCommandSource source,
            @Named("item") @Suggest({"apple", "stone"}) String item,
            @Optional @Named("receiver") String receiver,
            @Flag("amount") @Suggest({"1", "64"}) Integer amount,
            @Switch("silent") boolean silent
    ) {
        answers.answer(source, "give item=" + item + " receiver=" + receiver + " amount=" + amount + " silent=" + silent);
    }

    @SubCommand("offset")
    public void offset(BukkitCommandSource source, @Named("offset") Offset offset, @Named("label") String label) {
        answers.answer(source, "offset " + offset.x() + " " + offset.y() + " " + offset.z() + " label=" + label);
    }

    /** The value of its flag has three tokens. */
    @SubCommand("drop")
    public void drop(
            BukkitCommandSource source,
            @Named("item") @Suggest({"apple", "stone"}) String item,
            @Flag("at") @Suggest({"0", "100"}) Offset at
    ) {
        answers.answer(source, "drop item=" + item + " at=" + at.x() + " " + at.y() + " " + at.z());
    }

    @SubCommand("warp")
    public void warp(BukkitCommandSource source, @Named("warp") Warp warp) {
        answers.answer(source, "warp " + warp.name());
    }

    @SubCommand("player")
    public void player(BukkitCommandSource source, @Named("player") Player player) {
        answers.answer(source, "player " + player.getName());
    }

    /** Takes {@code <world>;<x>;<y>;<z>}, and {@code ~} for the player's own coordinates. */
    @SubCommand("location")
    public void location(BukkitCommandSource source, @Named("location") Location location) {
        answers.answer(source, "location " + location.getWorld().getName()
                                       + " " + location.getX() + " " + location.getY() + " " + location.getZ());
    }

    @SubCommand("color")
    public void color(BukkitCommandSource source, @Named("color") @SuggestionProvider(ColorSuggestions.class) String color) {
        answers.answer(source, "color " + color);
    }

    @SubCommand("kit")
    public void kit(BukkitCommandSource source, @Named("kit") @SuggestionProvider(KitSuggestions.class) String kit) {
        answers.answer(source, "kit " + kit);
    }

    @SubCommand("account")
    public void account(
            BukkitCommandSource source,
            @Named("holder") @SuggestionProvider(AccountSuggestions.class) String holder,
            @Flag("to") @SuggestionProvider(AccountSuggestions.class) String to
    ) {
        answers.answer(source, "account holder=" + holder + " to=" + to);
    }

    @SubCommand("secret")
    @Permission(SECRET_PERMISSION)
    public void secret(BukkitCommandSource source) {
        answers.answer(source, "secret");
    }

    /** Runs when it is entered for the second time. */
    @SubCommand("reset")
    @Confirm
    public void reset(BukkitCommandSource source, @Named("arena") String arena, @Switch("force") boolean force) {
        answers.answer(source, "reset arena=" + arena + " force=" + force);
    }

    @SubCommand("fly")
    public void fly(Player player) {
        answers.answer(imperat.wrapSender(player), "fly");
    }

    @SubCommand("maintenance")
    public void maintenance(ConsoleCommandSender console) {
        answers.answer(imperat.wrapSender(console), "maintenance");
    }

    /** The answer comes from {@link #onFailedFuture}. */
    @SubCommand("future")
    public CompletableFuture<Void> future(BukkitCommandSource source) {
        return CompletableFuture.failedFuture(new FailedFutureException("expected"));
    }

    @ExceptionHandler(FailedFutureException.class)
    public void onFailedFuture(FailedFutureException error, CommandContext<BukkitCommandSource> context) {
        answers.answer(context.source(), "future failed: " + error.getMessage());
    }

    /** Registers or unregisters {@code /smokelate} while the server is running. */
    @SubCommand("late")
    public void late(BukkitCommandSource source, @Named("state") @Values({"on", "off"}) @Suggest({"on", "off"}) String state) {
        try {
            if (state.equals("on")) {
                imperat.registerCommand(new LateCommand(answers));
            } else {
                imperat.unregisterCommand("smokelate");
            }
            answers.answer(source, "late " + state);
        } catch (RuntimeException e) {
            answers.answer(source, "late " + state + " failed: " + e);
        }
    }
}
