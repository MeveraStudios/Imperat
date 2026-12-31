package studio.mevera.imperat;

import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.ParseOrder;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.InvalidSyntaxException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static studio.mevera.imperat.SlashInvoker.bool;
import static studio.mevera.imperat.SlashInvoker.integer;
import static studio.mevera.imperat.SlashInvoker.text;

/** The literals of a {@link PathwayCommand} are subcommands on Discord, like those of a {@link SubCommand}. */
@DisplayName("Slash commands of pathways with literals")
final class SlashPathwayCommandTest {

    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final SlashInvoker invoker = new SlashInvoker(
            JdaImperat.builder(SlashInvoker.jda())
                    .exceptionHandler(InvalidSyntaxException.class, (error, ctx) -> calls.add("invalid"))
                    .exceptionHandler(CommandException.class, (error, ctx) -> calls.add(error.getClass().getSimpleName())));

    // ---------------------------------------------------------------- the place of a literal

    @Test
    void aLiteralIsASubcommandWithTheOptionsOfItsPathway() {
        invoker.register("warp", new Warp());

        assertThat(shown("warp")).containsExactlyInAnyOrder("go-to: name! world!", "list:");

        invoker.invoke("warp go-to", Map.of("name", text("my base"), "world", text("nether")));
        invoker.invoke("warp list", Map.of());
        assertThat(calls).containsExactly("go to my base in nether", "list");
    }

    @Test
    void twoLiteralsAreAGroupAndItsSubcommand() {
        invoker.register("home", new Home());

        assertThat(shown("home")).containsExactlyInAnyOrder("old-homes delete-all: world!", "old-homes archive-by-year: year!");

        invoker.invoke("home old-homes delete-all", Map.of("world", text("nether")));
        invoker.invoke("home old-homes archive-by-year", Map.of("year", integer(2020)));
        assertThat(calls).containsExactly("delete nether", "archive 2020");
    }

    @Test
    void literalsAfterAnArgumentAreMappedLikeSubcommandsAttachedToIt() {
        var attached = new SlashInvoker().register("rank", new AttachedRank());
        invoker.register("rank", new FlatRank());

        assertThat(shown("rank"))
                .containsExactlyInAnyOrder("permission set: rank! perm! value", "permission list: rank!")
                .containsExactlyInAnyOrderElementsOf(shown(attached, "rank"));

        invoker.invoke("rank permission set", Map.of("rank", text("Vice Admin"), "perm", text("a.b"), "value", bool(false)));
        invoker.invoke("rank permission set", Map.of("rank", text("mod"), "perm", text("c")));
        invoker.invoke("rank permission list", Map.of("rank", text("mod")));
        assertThat(calls).containsExactly("Vice Admin a.b false", "mod c true", "list mod");
    }

    @Test
    void onlyTheFirstNameOfALiteralIsShown() {
        invoker.register("warp", new Aliased());

        assertThat(shown("warp")).containsExactlyInAnyOrder("go-to: name!", "set: name!");

        invoker.invoke("warp go-to", Map.of("name", text("base")));
        invoker.invoke("warp set", Map.of("name", text("base")));
        assertThat(calls).containsExactly("go to base", "set base");
    }

    @Test
    void literalsOfABuiltPathwayAreSubcommandsToo() {
        invoker.register(Command.create(invoker.imperat(), "team")
                                 .pathway(CommandPathway.<JdaCommandSource>builder()
                                                  .arguments(Argument.literal(invoker.imperat(), "add"))
                                                  .arguments(Argument.requiredText("member"))
                                                  .execute((source, ctx) -> calls.add("add " + ctx.getArgument("member"))))
                                 .build());

        assertThat(shown("team")).containsExactly("add: member!");

        invoker.invoke("team add", Map.of("member", text("bob")));
        assertThat(calls).containsExactly("add bob");
    }

    // ---------------------------------------------------------------- options

    @Test
    void optionsKeepTheirNamesFlagsAndDescriptions() {
        invoker.register("mail", new Mail());

        SubcommandData send = data(invoker, "mail").getSubcommands().get(0);
        assertThat(send.getDescription()).isEqualTo("Sends a mail");
        assertThat(send.getOptions()).extracting(OptionData::getName)
                .startsWith("playername", "message").containsExactlyInAnyOrder("playername", "message", "priority", "silent");
        assertThat(send.getOptions()).extracting(OptionData::isRequired).containsExactly(true, true, false, false);
        assertThat(send.getOptions().get(0).getDescription()).isEqualTo("Who gets it");

        invoker.invoke("mail send", Map.of(
                "playername", text("Bob B"), "message", text(" -silent  or not "), "priority", integer(3)));
        invoker.invoke("mail send", Map.of("playername", text("Bob"), "message", text("hi"), "silent", bool(true)));
        assertThat(calls).containsExactly("Bob B [ -silent  or not ] priority=3 silent=false", "Bob [hi] priority=null silent=true");
    }

    @Test
    void pathwaysOfOneSubcommandOnlyRequireWhatAllOfThemNeed() {
        invoker.register("warp", new ShortFirst());
        invoker.register("jump", new LongFirst());

        assertThat(shown("warp")).containsExactly("go-to: name! world");
        assertThat(shown("jump")).containsExactly("go-to: name! world");

        for (String root : List.of("warp", "jump")) {
            invoker.invoke(root + " go-to", Map.of("name", text("base")));
            invoker.invoke(root + " go-to", Map.of("name", text("base"), "world", text("nether")));
        }
        assertThat(calls).containsExactly("short base", "long base nether", "short base", "long base nether");
    }

    @Test
    void optionsThatFitNoPathwayRunNone() {
        invoker.register("stats", new Stats());
        invoker.register("nested", new NestedStats());

        for (String root : List.of("stats", "nested")) {
            assertThat(shown(root)).containsExactly("reset: player season", "wipe all: player season");
            for (String reset : List.of(root + " reset", root + " wipe all")) {
                invoker.invoke(reset, Map.of("player", text("bob")));
                invoker.invoke(reset, Map.of("season", integer(3)));
                assertThat(calls).as(reset).containsExactly("invalid", "invalid");

                invoker.invoke(reset, Map.of());
                invoker.invoke(reset, Map.of("player", text("bob"), "season", integer(3)));
                assertThat(calls).as(reset).containsExactly("invalid", "invalid", "everything", "bob 3");
                calls.clear();
            }
        }
    }

    /** By the error handlers that every bot starts with, which follow the literals up to the root for the usage. */
    @Test
    void optionsThatFitNoPathwayAreAnswered() {
        var bot = new SlashInvoker().register("stats", new Stats()).register("item", new Sales());

        assertThat(answer(bot, "stats wipe all", Map.of("season", integer(3)))).contains("/stats wipe all <player> <season>");
        assertThat(answer(bot, "item stock sell", Map.of())).contains("Invalid command usage: '/item stock sell'");
        assertThat(answer(bot, "item stock sell", Map.of("price", integer(3)))).contains("/item stock sell <name>");
        assertThat(calls).isEmpty();
    }

    private static String answer(SlashInvoker bot, String path, Map<String, OptionMapping> options) {
        var interaction = new FakeInteraction();
        // Literals that are each other's parents would keep this thread busy for good.
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> bot.invoke(interaction.event(), path, options));
        return String.join("\n", interaction.channel());
    }

    // ---------------------------------------------------------------- mixed roots

    @Test
    void aSubcommandDoesNotShowTheOptionsOfThePathwaysBesideIt() {
        invoker.register("rank", new RankWithReload());

        assertThat(shown("rank")).containsExactlyInAnyOrder(
                "permission list: rank!", "limit: amount!", "reload: page", "top: rank!");

        invoker.invoke("rank reload", Map.of());
        invoker.invoke("rank reload", Map.of("page", integer(2)));
        invoker.invoke("rank top", Map.of("rank", text("mod")));
        invoker.invoke("rank permission list", Map.of("rank", text("mod")));
        assertThat(calls).containsExactly("reload null", "reload 2", "top mod", "list mod");
    }

    @Test
    void pathwaysStandBesideSubcommands() {
        invoker.register("shop", new Shop());

        // As for every root with subcommands, its own @Execute is not offered. The options of a pathway stay with it.
        assertThat(shown("shop")).containsExactlyInAnyOrder(
                "open: page", "item buy: item!", "item sell: item! price!", "search: query!", "item refund: receipt!");

        invoker.invoke("shop open", Map.of("page", integer(2)));
        invoker.invoke("shop item buy", Map.of("item", text("iron sword")));
        invoker.invoke("shop item sell", Map.of("item", text("sword"), "price", integer(9)));
        invoker.invoke("shop item refund", Map.of("receipt", text("r1")));
        invoker.invoke("shop search", Map.of("query", text("a b")));
        assertThat(calls).containsExactly("open 2", "buy iron sword", "sell sword 9", "refund r1", "search a b");
    }

    @Test
    void aPathwayMayExtendASubcommandThatRunsItself() {
        invoker.register("warp", new ExtendedSubcommand());

        assertThat(shown("warp")).containsExactly("set: name! world");

        invoker.invoke("warp set", Map.of("name", text("base")));
        invoker.invoke("warp set", Map.of("name", text("base"), "world", text("nether")));
        assertThat(calls).containsExactly("set base", "set base in nether");
    }

    @Test
    void theOrderOfASubcommandAndThePathwayThatExtendsItDoesNotMatter() {
        invoker.register("warp", new SubcommandFirst());
        invoker.register("jump", new PathwayFirst());

        assertThat(shown("warp")).containsExactly("set: world slot");
        assertThat(shown("jump")).containsExactly("set: world slot");

        for (String root : List.of("warp", "jump")) {
            invoker.invoke(root + " set", Map.of("slot", integer(2)));
            invoker.invoke(root + " set", Map.of("world", text("nether")));
        }
        assertThat(calls).containsExactly("slot 2", "world nether", "slot 2", "world nether");
    }

    @Test
    void aSubcommandAttachedToAnArgumentOfAPathwayKeepsThatOption() {
        invoker.register("rank", new RankWithTop());

        assertThat(shown("rank")).containsExactlyInAnyOrder("permission list: rank!", "top: rank! page");

        invoker.invoke("rank top", Map.of("rank", text("mod"), "page", integer(2)));
        assertThat(calls).containsExactly("top mod 2");
    }

    @Test
    void aBuiltSubcommandAttachedToAnArgumentOfAPathwayKeepsThatOption() {
        invoker.register(Command.create(invoker.imperat(), "rank")
                                 .pathway(CommandPathway.<JdaCommandSource>builder()
                                                  .arguments(Argument.requiredText("rank"))
                                                  .arguments(Argument.literal(invoker.imperat(), "list"))
                                                  .execute((source, ctx) -> calls.add("list " + ctx.getArgument("rank"))))
                                 .subCommand(Command.create(invoker.imperat(), "top")
                                                     .pathway(CommandPathway.<JdaCommandSource>builder()
                                                                      .arguments(Argument.requiredInt("page"))
                                                                      .execute((source, ctx) -> calls.add(
                                                                              "top " + ctx.getArgument("rank") + " " + ctx.getArgument("page"))))
                                                     .build(), "<rank>")
                                 .build());

        assertThat(shown("rank")).containsExactlyInAnyOrder("list: rank!", "top: rank! page!");

        invoker.invoke("rank list", Map.of("rank", text("mod")));
        invoker.invoke("rank top", Map.of("rank", text("mod"), "page", integer(2)));
        assertThat(calls).containsExactly("list mod", "top mod 2");
    }

    @Test
    void aSubcommandAttachedBehindALiteralIsShownBehindIt() {
        var nested = new SlashInvoker().register("warp", new NestedWarpDeletion());
        invoker.register("warp", new WarpDeletion());

        assertThat(shown("warp"))
                .containsExactly("go-to delete: name! world", "go-to share-with: name! player! world")
                .containsExactlyElementsOf(shown(nested, "warp"));

        invoker.invoke("warp go-to delete", Map.of("name", text("my base")));
        invoker.invoke("warp go-to delete", Map.of("name", text("base"), "world", text("nether")));
        invoker.invoke("warp go-to share-with", Map.of("name", text("base"), "player", text("bob")));
        assertThat(calls).containsExactly("delete my base null", "delete base nether", "share base with bob");
    }

    @Test
    void aSubcommandWithPathwaysOfItsOwnRunsAsARootToo() {
        invoker.register("item", new Market()); // The last of its two roots, so "market" is there too.

        assertThat(shown("market")).containsExactly("item sell: price!");
        assertThat(shown("item")).containsExactly("sell: price!");

        invoker.invoke("market item sell", Map.of("price", integer(3)));
        invoker.invoke("item sell", Map.of("price", integer(3)));
        assertThat(calls).containsExactly("sell 3", "sell 3");
    }

    @Test
    void classesThatShareARootShareItsSlashCommand() {
        invoker.register("warp", new Warp());
        invoker.imperat().registerCommand(new MoreWarp());

        assertThat(shown(new SlashCommandMapper().mapCommand(invoker.imperat().getCommand("warp")).commandData()))
                .containsExactlyInAnyOrder("go-to: name! world!", "list:", "remove: name!");
    }

    // ---------------------------------------------------------------- what Discord cannot express

    @Test
    void aPathwayAboveAnotherOneIsLeftOutLikeACommandAboveItsSubcommands() {
        var nested = new SlashInvoker().register("warp", new NestedWarp());
        invoker.register("warp", new WarpAboveWarp());

        assertThat(shown("warp"))
                .containsExactly("home set: name!")
                .containsExactlyElementsOf(shown(nested, "warp"));
        assertThat(invoker.imperat().getSlashMapping("warp").invocationFor(null, "home")).isNull();
        assertThat(invoker.imperat().getSlashMapping("warp").invocationFor(null, null)).isNull();

        invoker.invoke("warp home set", Map.of("name", text("base")));
        assertThat(calls).containsExactly("set base");
    }

    @Test
    void anImpossibleCommandFailsWithItsName() {
        invoker.imperat().registerCommand(new ClashingSubcommands());
        invoker.imperat().registerCommand(new ClashingPathways());

        for (String name : List.of("nested", "flat")) {
            var command = invoker.imperat().getCommand(name);
            assertThatThrownBy(() -> new SlashCommandMapper().mapCommand(command))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("'" + name + "'").hasMessageContaining("b-c");
        }
    }

    // ---------------------------------------------------------------- what stays as it is

    @Test
    void aPathwayWithoutLiteralsStaysARootCommand() {
        invoker.register("ping", new Ping());

        assertThat(data(invoker, "ping").getSubcommands()).isEmpty();
        assertThat(data(invoker, "ping").getOptions()).extracting(OptionData::getName).containsExactly("target", "count");

        invoker.invoke("ping", Map.of("target", text("a b")));
        assertThat(calls).containsExactly("ping a b null");
    }

    @Test
    void aSubcommandAttachedBehindASiblingKeepsItsPlace() {
        invoker.register("home", new SiblingHome());

        // The tree has "delete" behind "set", but a group "set" would take the working "set" away from Discord.
        assertThat(shown("home")).containsExactly("delete: name!", "set: name!");

        invoker.invoke("home set", Map.of("name", text("base")));
        assertThat(calls).containsExactly("set base");
    }

    // ---------------------------------------------------------------- helpers

    /** One line for each runnable subcommand with its options in order, {@code !} marking the required ones. */
    private List<String> shown(String command) {
        return shown(invoker, command);
    }

    private static List<String> shown(SlashInvoker invoker, String command) {
        return shown(data(invoker, command));
    }

    private static List<String> shown(SlashCommandData data) {
        assertThat(data.getOptions()).as("options of the root").isEmpty();
        Map<String, SubcommandData> subcommands = new TreeMap<>();
        data.getSubcommands().forEach(sub -> subcommands.put(sub.getName(), sub));
        for (SubcommandGroupData group : data.getSubcommandGroups()) {
            group.getSubcommands().forEach(sub -> subcommands.put(group.getName() + " " + sub.getName(), sub));
        }
        return subcommands.entrySet().stream()
                       .map(entry -> entry.getKey() + ":" + entry.getValue().getOptions().stream()
                                                                     .map(option -> " " + option.getName() + (option.isRequired() ? "!" : ""))
                                                                     .collect(Collectors.joining()))
                       .toList();
    }

    private static SlashCommandData data(SlashInvoker invoker, String command) {
        return invoker.imperat().getSlashMapping(command).commandData();
    }

    // ---------------------------------------------------------------- commands

    public final class Warp {

        @PathwayCommand("warp go-to <name> <world>")
        public void goTo(JdaCommandSource source, @Named("name") String name, @Named("world") String world) {
            calls.add("go to " + name + " in " + world);
        }

        @PathwayCommand("warp list")
        public void list(JdaCommandSource source) {
            calls.add("list");
        }
    }

    public final class MoreWarp {

        @PathwayCommand("warp remove <name>")
        public void remove(JdaCommandSource source, @Named("name") String name) {
            calls.add("remove " + name);
        }
    }

    public final class Home {

        @PathwayCommand("home old-homes delete-all <world>")
        public void delete(JdaCommandSource source, @Named("world") String world) {
            calls.add("delete " + world);
        }

        @PathwayCommand("home old-homes archive by-year <year>")
        public void archive(JdaCommandSource source, @Named("year") int year) {
            calls.add("archive " + year);
        }
    }

    public final class FlatRank {

        @PathwayCommand("rank <rank> permission set <perm> [value]")
        public void set(
                JdaCommandSource source,
                @Named("rank") String rank,
                @Named("perm") String perm,
                @Named("value") @Default("true") boolean value
        ) {
            calls.add(rank + " " + perm + " " + value);
        }

        @PathwayCommand("rank <rank> permission list")
        public void list(JdaCommandSource source, @Named("rank") String rank) {
            calls.add("list " + rank);
        }
    }

    @RootCommand("rank")
    public static final class AttachedRank {

        @Execute
        public void info(JdaCommandSource source, @Named("rank") String rank) {
        }

        @SubCommand(value = "permission", attachTo = "<rank>")
        public static final class Permission {

            @SubCommand("set")
            public void set(
                    JdaCommandSource source,
                    @InheritedArg @Named("rank") String rank,
                    @Named("perm") String perm,
                    @Named("value") @Default("true") boolean value
            ) {
            }

            @SubCommand("list")
            public void list(JdaCommandSource source, @InheritedArg @Named("rank") String rank) {
            }
        }
    }

    public final class Aliased {

        @PathwayCommand("warp|warps go-to|tp <name>")
        public void goTo(JdaCommandSource source, @Named("name") String name) {
            calls.add("go to " + name);
        }

        @PathwayCommand("warp set|add|create <name>")
        public void set(JdaCommandSource source, @Named("name") String name) {
            calls.add("set " + name);
        }
    }

    public final class Mail {

        @PathwayCommand("mail send <playerName> -silent -priority <message>")
        @Description("Sends a mail")
        public void send(
                JdaCommandSource source,
                @Named("playerName") @Description("Who gets it") String playerName,
                @Switch("silent") boolean silent,
                @Flag("priority") Integer priority,
                @Named("message") @Greedy String message
        ) {
            calls.add(playerName + " [" + message + "] priority=" + priority + " silent=" + silent);
        }
    }

    public final class ShortFirst {

        @PathwayCommand("warp go-to <name>")
        @ParseOrder(1)
        public void goTo(JdaCommandSource source, @Named("name") String name) {
            calls.add("short " + name);
        }

        @PathwayCommand("warp go-to <name> <world>")
        @ParseOrder(2)
        public void goTo(JdaCommandSource source, @Named("name") String name, @Named("world") String world) {
            calls.add("long " + name + " " + world);
        }
    }

    public final class LongFirst {

        @PathwayCommand("jump go-to <name> <world>")
        @ParseOrder(1)
        public void goTo(JdaCommandSource source, @Named("name") String name, @Named("world") String world) {
            calls.add("long " + name + " " + world);
        }

        @PathwayCommand("jump go-to <name>")
        @ParseOrder(2)
        public void goTo(JdaCommandSource source, @Named("name") String name) {
            calls.add("short " + name);
        }
    }

    @RootCommand("shop")
    public final class Shop {

        @Execute
        public void shop(JdaCommandSource source) {
            calls.add("shop");
        }

        @SubCommand("open")
        public void open(JdaCommandSource source, @Named("page") @Optional Integer page) {
            calls.add("open " + page);
        }

        @SubCommand("item")
        public final class Item {

            @SubCommand("buy")
            public void buy(JdaCommandSource source, @Named("item") String item) {
                calls.add("buy " + item);
            }
        }

        @PathwayCommand("shop item sell <item> <price>")
        public void sell(JdaCommandSource source, @Named("item") String item, @Named("price") int price) {
            calls.add("sell " + item + " " + price);
        }

        @PathwayCommand("shop item refund <receipt>")
        public void refund(JdaCommandSource source, @Named("receipt") String receipt) {
            calls.add("refund " + receipt);
        }

        @PathwayCommand("shop search <query>")
        public void search(JdaCommandSource source, @Named("query") String query) {
            calls.add("search " + query);
        }
    }

    @RootCommand("warp")
    public final class ExtendedSubcommand {

        @SubCommand("set")
        public void set(JdaCommandSource source, @Named("name") String name) {
            calls.add("set " + name);
        }

        @PathwayCommand("warp set <name> <world>")
        public void set(JdaCommandSource source, @Named("name") String name, @Named("world") String world) {
            calls.add("set " + name + " in " + world);
        }
    }

    @RootCommand("warp")
    public final class SubcommandFirst {

        @SubCommand("set")
        public void slot(JdaCommandSource source, @Named("slot") int slot) {
            calls.add("slot " + slot);
        }

        @PathwayCommand("warp set <world>")
        public void world(JdaCommandSource source, @Named("world") String world) {
            calls.add("world " + world);
        }
    }

    @RootCommand("jump")
    public final class PathwayFirst {

        @PathwayCommand("jump set <world>")
        public void world(JdaCommandSource source, @Named("world") String world) {
            calls.add("world " + world);
        }

        @SubCommand("set")
        public void slot(JdaCommandSource source, @Named("slot") int slot) {
            calls.add("slot " + slot);
        }
    }

    public final class Stats {

        @PathwayCommand("stats reset")
        public void reset(JdaCommandSource source) {
            calls.add("everything");
        }

        @PathwayCommand("stats reset <player> <season>")
        public void reset(JdaCommandSource source, @Named("player") String player, @Named("season") int season) {
            calls.add(player + " " + season);
        }

        @PathwayCommand("stats wipe all")
        public void wipe(JdaCommandSource source) {
            calls.add("everything");
        }

        @PathwayCommand("stats wipe all <player> <season>")
        public void wipe(JdaCommandSource source, @Named("player") String player, @Named("season") int season) {
            calls.add(player + " " + season);
        }
    }

    @RootCommand("nested")
    public final class NestedStats {

        @SubCommand("reset")
        public final class Reset {

            @Execute
            @ParseOrder(1)
            public void one(JdaCommandSource source, @Named("player") String player, @Named("season") int season) {
                calls.add(player + " " + season);
            }

            @Execute
            @ParseOrder(2)
            public void all(JdaCommandSource source) {
                calls.add("everything");
            }
        }

        @SubCommand("wipe")
        public final class Wipe {

            @SubCommand("all")
            public final class All {

                @Execute
                @ParseOrder(1)
                public void one(JdaCommandSource source, @Named("player") String player, @Named("season") int season) {
                    calls.add(player + " " + season);
                }

                @Execute
                @ParseOrder(2)
                public void all(JdaCommandSource source) {
                    calls.add("everything");
                }
            }
        }
    }

    public final class Sales {

        @PathwayCommand("item stock sell <name>")
        @ParseOrder(1)
        public void sell(JdaCommandSource source, @Named("name") String name) {
            calls.add("sell " + name);
        }

        @PathwayCommand("item stock sell <name> <price>")
        @ParseOrder(2)
        public void sell(JdaCommandSource source, @Named("name") String name, @Named("price") int price) {
            calls.add("sell " + name + " " + price);
        }
    }

    @RootCommand("rank")
    public final class RankWithReload {

        @PathwayCommand("rank <rank> permission list")
        public void list(JdaCommandSource source, @Named("rank") String rank) {
            calls.add("list " + rank);
        }

        @PathwayCommand("rank limit <amount>")
        public void limit(JdaCommandSource source, @Named("amount") int amount) {
            calls.add("limit " + amount);
        }

        @SubCommand("reload")
        public void reload(JdaCommandSource source, @Named("page") @Optional Integer page) {
            calls.add("reload " + page);
        }

        @SubCommand(value = "top", attachTo = "<rank>")
        public final class Top {

            @Execute
            public void top(JdaCommandSource source, @InheritedArg @Named("rank") String rank) {
                calls.add("top " + rank);
            }
        }
    }

    @RootCommand("rank")
    public final class RankWithTop {

        @PathwayCommand("rank <rank> permission list")
        public void list(JdaCommandSource source, @Named("rank") String rank) {
            calls.add("list " + rank);
        }

        @SubCommand(value = "top", attachTo = "<rank>")
        public final class Top {

            @Execute
            public void top(JdaCommandSource source, @InheritedArg @Named("rank") String rank, @Named("page") @Optional Integer page) {
                calls.add("top " + rank + " " + page);
            }
        }
    }

    @RootCommand("warp")
    public final class WarpDeletion {

        @PathwayCommand("warp go-to <name> [world]")
        public void goTo(JdaCommandSource source, @Named("name") String name, @Named("world") @Optional String world) {
            calls.add("go to " + name + " in " + world);
        }

        @SubCommand(value = "delete", attachTo = "<name>")
        public final class Delete {

            @Execute
            public void delete(
                    JdaCommandSource source,
                    @InheritedArg @Named("name") String name,
                    @InheritedArg @Named("world") @Optional String world
            ) {
                calls.add("delete " + name + " " + world);
            }
        }

        @SubCommand(value = "share", attachTo = "<name>")
        public final class Share {

            @SubCommand("with")
            public void share(JdaCommandSource source, @InheritedArg @Named("name") String name, @Named("player") String player) {
                calls.add("share " + name + " with " + player);
            }
        }
    }

    @RootCommand("warp")
    public static final class NestedWarpDeletion {

        @SubCommand("go-to")
        public static final class GoTo {

            @Execute
            public void goTo(JdaCommandSource source, @Named("name") String name, @Named("world") @Optional String world) {
            }

            @SubCommand(value = "delete", attachTo = "<name>")
            public void delete(
                    JdaCommandSource source,
                    @InheritedArg @Named("name") String name,
                    @InheritedArg @Named("world") @Optional String world
            ) {
            }

            @SubCommand(value = "share", attachTo = "<name>")
            public static final class Share {

                @SubCommand("with")
                public void share(JdaCommandSource source, @InheritedArg @Named("name") String name, @Named("player") String player) {
                }
            }
        }
    }

    @RootCommand("market")
    public final class Market {

        @SubCommand("item")
        public final class Item {

            @Execute
            public void show(JdaCommandSource source, @Named("id") int id) {
                calls.add("item " + id);
            }

            @PathwayCommand("item sell <price>")
            public void sell(JdaCommandSource source, @Named("price") int price) {
                calls.add("sell " + price);
            }
        }
    }

    @RootCommand("home")
    public final class SiblingHome {

        @Execute
        public void show(JdaCommandSource source, @Named("name") String name) {
            calls.add("home " + name);
        }

        @SubCommand("set")
        public void set(JdaCommandSource source, @Named("name") String name) {
            calls.add("set " + name);
        }

        @SubCommand(value = "delete", attachTo = "<name>")
        public final class Delete {

            @Execute
            public void delete(JdaCommandSource source, @InheritedArg @Named("name") String name) {
                calls.add("delete " + name);
            }
        }
    }

    public final class WarpAboveWarp {

        @PathwayCommand("warp")
        public void warp(JdaCommandSource source) {
            calls.add("warp");
        }

        @PathwayCommand("warp home")
        public void home(JdaCommandSource source) {
            calls.add("home");
        }

        @PathwayCommand("warp home set <name>")
        public void set(JdaCommandSource source, @Named("name") String name) {
            calls.add("set " + name);
        }
    }

    @RootCommand("warp")
    public static final class NestedWarp {

        @Execute
        public void warp(JdaCommandSource source) {
        }

        @SubCommand("home")
        public static final class Home {

            @Execute
            public void home(JdaCommandSource source) {
            }

            @SubCommand("set")
            public void set(JdaCommandSource source, @Named("name") String name) {
            }
        }
    }

    @RootCommand("nested")
    public static final class ClashingSubcommands {

        @SubCommand("a")
        public static final class A {

            @SubCommand("b-c")
            public void first(JdaCommandSource source) {
            }

            @SubCommand("b")
            public static final class B {

                @SubCommand("c")
                public void second(JdaCommandSource source) {
                }
            }
        }
    }

    public static final class ClashingPathways {

        @PathwayCommand("flat a b-c")
        public void first(JdaCommandSource source) {
        }

        @PathwayCommand("flat a b c")
        public void second(JdaCommandSource source) {
        }
    }

    public final class Ping {

        @PathwayCommand("ping <target> [count]")
        public void ping(JdaCommandSource source, @Named("target") String target, @Named("count") @Optional Integer count) {
            calls.add("ping " + target + " " + count);
        }
    }
}
