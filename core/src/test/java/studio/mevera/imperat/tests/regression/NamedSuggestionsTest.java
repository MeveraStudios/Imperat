package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Secret;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.FuzzyAutoCompleter;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Suggestions for one value of an input that has all of them by name, in any order. */
@DisplayName("Suggestions for named argument input")
class NamedSuggestionsTest {

    private static final TestCommandSource SOURCE = new TestCommandSource(System.out);

    private final Set<String> denied = new HashSet<>();
    private boolean admin;
    private final TestImperat imperat = TestImperatConfig.builder()
                                                .permissionChecker((source, permission) -> !denied.contains(permission))
                                                .sourceProvider(Admin.class, SourceProvider.onlyFor(source -> admin, source -> null))
                                                .build();

    /** Suggests the line before the text to complete, and the value of {@code later}. */
    public static final class Line implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            var line = context.arguments();
            assertThat(context.getArgToComplete().index()).isEqualTo(line.size() - 1);
            assertThat(line.getLast()).isEqualTo(context.getArgToComplete().value());
            assertThat(((NamedArgumentInput) line).value(argument.getName())).isEqualTo(line.getLast());
            List<String> found = new ArrayList<>(List.of(argument.getName() + line.subList(0, line.size() - 1)));
            String later = ((NamedArgumentInput) line).value("later");
            if (later != null) {
                found.add("later=" + later);
            }
            return found;
        }
    }

    // ---------------------------------------------------------------- what a provider sees

    @RootCommand("trade")
    public static class Trade {

        @Execute
        public void trade(
                TestCommandSource source,
                @Named("item") @SuggestionProvider(Line.class) String item,
                @Named("amount") @SuggestionProvider(Line.class) int amount,
                @Named("note") @Optional @SuggestionProvider(Line.class) String note,
                @Named("later") @Optional @SuggestionProvider(Line.class) Integer later,
                @Flag("to") @SuggestionProvider(Line.class) String to,
                @Switch("silent") boolean silent
        ) {
        }
    }

    @Test
    void theOtherValuesAreWhereATypedLineHasThem() {
        imperat.registerCommand(new Trade());

        assertThat(complete("trade", "item", Map.of())).containsExactly("item[]");
        assertThat(complete("trade", "amount", Map.of("item", "iron ore"))).containsExactly("amount[iron ore]");
        assertThat(complete("trade", "note", Map.of("item", "ore", "amount", "5"))).containsExactly("note[ore, 5]");
        assertThat(complete("trade", "to", Map.of("item", "ore", "amount", "5"))).containsExactly("to[ore, 5, -to]");
        assertThat(complete("trade", "amount", Map.of("item", "ore", "to", "bob", "silent", "true")))
                .containsExactly("amount[ore, -to, bob, -silent]");
        assertThat(complete("trade", "amount", Map.of("item", "ore", "silent", "false"))).containsExactly("amount[ore]");
    }

    @Test
    void aValueThatIsStillMissingKeepsItsPlace() {
        imperat.registerCommand(new Trade());

        assertThat(complete("trade", "amount", Map.of())).containsExactly("amount[]");
        assertThat(complete("trade", "later", Map.of("amount", "5"))).containsExactly("later[, 5, ]", "later=");
        assertThat(complete("trade", "to", Map.of("amount", "5"))).containsExactly("to[, 5, -to]");
    }

    /** The line of every question that {@link Recorder} was asked. */
    private static final List<List<String>> LINES = new ArrayList<>();

    public static final class Recorder implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            LINES.add(List.copyOf(context.arguments()));
            return List.of("found");
        }
    }

    @RootCommand("ban")
    public static class Ban {

        @Execute
        public void ban(
                TestCommandSource source,
                @Named("user") String user,
                @Named("days") int days,
                @Named("note") @Optional @SuggestionProvider(Recorder.class) String note,
                @Flag("by") @SuggestionProvider(Recorder.class) String by
        ) {
        }
    }

    @Test
    void aProviderIsAskedOnceEvenIfTheLastRequiredValueIsMissing() {
        imperat.registerCommand(new Ban());

        assertThat(linesFor("ban", "note", Map.of("user", "bob"))).containsExactly(List.of("bob", "", ""));
        assertThat(linesFor("ban", "note", Map.of())).containsExactly(List.of("", "", ""));
        assertThat(linesFor("ban", "by", Map.of("user", "bob"))).containsExactly(List.of("bob", "", "-by", ""));
        assertThat(linesFor("ban", "by", Map.of())).containsExactly(List.of("", "", "-by", ""));
        assertThat(linesFor("ban", "by", Map.of("user", "bob", "days", "3"))).containsExactly(List.of("bob", "3", "-by", ""));
        assertThat(linesFor("ban", "by", Map.of("note", "rude")))
                .containsExactly(List.of("", "", "rude", "-by", ""));
    }

    private List<List<String>> linesFor(String command, String argument, Map<String, String> others) {
        LINES.clear();
        assertThat(complete(command, argument, others)).containsExactly("found");
        return List.copyOf(LINES);
    }

    @RootCommand("give")
    public static class FlagOnDefault {

        @Execute
        public void all(TestCommandSource source, @Flag("by") @Suggest("me") String by) {
        }

        @Execute
        public void one(TestCommandSource source, @Named("user") String user) {
        }
    }

    @Test
    void aCommandWithoutArgumentsCompletesItsFlags() {
        imperat.registerCommand(new FlagOnDefault());

        assertThat(complete("give", "by", Map.of())).containsExactly("me");
        assertThat(complete("give", "by", Map.of("user", "bob"))).isEmpty();
    }

    @Test
    void aValueThatIsTypedLaterIsKnownByItsName() {
        imperat.registerCommand(new Trade());

        assertThat(complete("trade", "item", Map.of("amount", "5", "later", "soon"))).containsExactly("item[]", "later=soon");
    }

    @Test
    void otherValuesNeedNotBeValid() {
        imperat.registerCommand(new Trade());

        assertThat(complete("trade", "note", Map.of("item", "ore", "amount", "many"))).containsExactly("note[ore, many]");
    }

    @RootCommand("group")
    public static class Group {

        @Execute
        public void info(TestCommandSource source, @Named("group") @SuggestionProvider(Line.class) String group) {
        }

        @SubCommand(value = "grant", attachTo = "<group>")
        public void grant(
                TestCommandSource source,
                @InheritedArg @Named("group") String group,
                @Named("permission") @SuggestionProvider(Line.class) String permission
        ) {
        }
    }

    @Test
    void subcommandsStandBehindTheArgumentTheyAreAttachedTo() {
        imperat.registerCommand(new Group());

        assertThat(complete("group", List.of("grant"), "permission", "", Map.of("group", "admins")))
                .containsExactly("permission[admins, grant]");
        assertThat(complete("group", List.of("grant"), "permission", "", Map.of())).containsExactly("permission[, grant]");
        assertThat(complete("group", List.of("grant"), "group", "", Map.of("permission", "fly"))).containsExactly("group[]");
    }

    // ---------------------------------------------------------------- filters and overloads

    @RootCommand("warp")
    public static class Warp {

        @Execute
        public void toPlace(TestCommandSource source, @Named("to") @Suggest({"spawn", "Shop", "arena"}) String place) {
        }

        @Execute
        public void toFloor(
                TestCommandSource source,
                @Named("to") @Suggest({"1", "2", "spawn"}) int number,
                @Named("side") @Suggest({"left", "right"}) String side
        ) {
        }
    }

    @Test
    void overloadsThatShareANameAllSuggest() {
        imperat.registerCommand(new Warp());

        assertThat(complete("warp", "to", Map.of())).containsExactlyInAnyOrder("spawn", "Shop", "arena", "1", "2");
        assertThat(complete("warp", "to", Map.of("side", "left"))).containsExactly("1", "2", "spawn");
        assertThat(complete("warp", "side", Map.of())).containsExactly("left", "right");
    }

    @Test
    void theTextSoFarFiltersLikeInATypedLine() {
        imperat.registerCommand(new Warp());

        assertThat(complete("warp", List.of(), "to", "s", Map.of())).containsExactlyInAnyOrder("spawn", "Shop");
        assertThat(complete("warp", List.of(), "to", "hop", Map.of())).isEmpty();

        var command = imperat.getCommand("warp");
        assertThat(new FuzzyAutoCompleter<>(command).autoComplete(context(command, List.of(), "to", "HOP", Map.of())).join())
                .containsExactly("Shop");
    }

    @Test
    void namesAndValuesThatFitNoPathwayGetNothing() {
        imperat.registerCommand(new Warp());

        assertThat(complete("warp", "height", Map.of())).isEmpty();
        assertThat(complete("warp", "to", Map.of("height", "5"))).isEmpty();
        assertThat(complete("warp", List.of("home"), "to", "", Map.of())).isEmpty();
    }

    @RootCommand("mixed")
    public static class SwitchAndText {

        @Execute
        public void text(TestCommandSource source, @Named("loud") @Suggest("very") String loud) {
        }

        @SubCommand("sub")
        public void toggle(TestCommandSource source, @Switch("loud") boolean loud) {
        }
    }

    @Test
    void aSwitchHasNoTextToComplete() {
        imperat.registerCommand(new SwitchAndText());

        assertThat(complete("mixed", "loud", Map.of())).containsExactly("very");
        assertThat(complete("mixed", List.of("sub"), "loud", "", Map.of())).doesNotContain("-loud", "true");
        assertThat(complete("mixed", List.of("sub"), "loud", "true", Map.of())).doesNotContain("-loud", "true");
    }

    // ---------------------------------------------------------------- who may see them

    @RootCommand("vault")
    @Permission("vault")
    public static class Vault {

        @SubCommand("open")
        @Permission("open")
        public void open(
                TestCommandSource source,
                @Named("box") @Permission("box") @Suggest("gold") String box,
                @Flag("key") @Permission("key") @Suggest("master") String key
        ) {
        }

        @SubCommand("hidden")
        @Secret
        public void hidden(TestCommandSource source, @Named("box") @Suggest("treasure") String box) {
        }
    }

    @Test
    void everyPermissionOnTheWayIsNeeded() {
        imperat.registerCommand(new Vault());
        assertThat(complete("vault", List.of("open"), "box", "", Map.of())).containsExactly("gold");
        assertThat(complete("vault", List.of("open"), "key", "", Map.of())).containsExactly("master");

        for (String permission : List.of("vault", "open")) {
            denied.add(permission);
            assertThat(complete("vault", List.of("open"), "box", "", Map.of())).as(permission).isEmpty();
            assertThat(complete("vault", List.of("open"), "key", "", Map.of())).as(permission).isEmpty();
            denied.clear();
        }
        denied.add("box"); // which the command cannot run without
        assertThat(complete("vault", List.of("open"), "box", "", Map.of())).isEmpty();
        denied.clear();
        denied.add("key");
        assertThat(complete("vault", List.of("open"), "key", "", Map.of())).isEmpty();
    }

    /** The two overloads share the node of {@code t}, and it holds the argument of the one that came first. */
    @RootCommand("short")
    public static class OpenIsShorter {

        @Execute
        public void open(TestCommandSource source, @Named("t") @Suggest("public") String t) {
        }

        @Execute
        @Permission("staff")
        public void staff(TestCommandSource source, @Named("t") @Suggest("secret") String t, @Named("n") int n) {
        }
    }

    @RootCommand("long")
    public static class OpenIsLonger {

        @Execute
        @Permission("staff")
        public void staff(TestCommandSource source, @Named("t") @Suggest("secret") String t) {
        }

        @Execute
        public void open(TestCommandSource source, @Named("t") @Suggest("public") String t, @Named("n") int n) {
        }
    }

    private CommandPathway.Builder<TestCommandSource> pathway(String suggestion, String permission, boolean isLonger) {
        List<Argument<TestCommandSource>> arguments = new ArrayList<>();
        arguments.add(Argument.<TestCommandSource>requiredText("t").suggest(suggestion).build());
        if (isLonger) {
            arguments.add(Argument.<TestCommandSource>requiredText("n").build());
        }
        var builder = CommandPathway.<TestCommandSource>builder().arguments(arguments).execute((source, context) -> { });
        return permission == null ? builder : builder.permission(PermissionsData.of(permission));
    }

    @Test
    void overloadsWithTheSameArgumentEachSuggestTheirOwn() {
        imperat.registerCommand(new OpenIsShorter());
        imperat.registerCommand(new OpenIsLonger());
        imperat.registerSimpleCommand(Command.create(imperat, "open-first")
                .pathway(pathway("public", null, false)).pathway(pathway("secret", "staff", true)).build());
        imperat.registerSimpleCommand(Command.create(imperat, "staff-first")
                .pathway(pathway("secret", "staff", true)).pathway(pathway("public", null, false)).build());

        for (String command : List.of("short", "long", "open-first", "staff-first")) {
            assertThat(complete(command, "t", Map.of())).as(command).containsExactlyInAnyOrder("public", "secret");
            denied.add("staff");
            assertThat(complete(command, "t", Map.of())).as(command).containsExactly("public");
            denied.clear();
        }
        denied.add("staff");
        assertThat(complete("short", "t", Map.of("n", "1"))).isEmpty();
        assertThat(complete("long", "t", Map.of("n", "1"))).containsExactly("public");
    }

    @RootCommand("target")
    public static class OverloadsForSources {

        @Execute
        public void root(Admin admin, @Named("t") @Suggest("root") String t) {
        }

        @Execute
        public void anyone(TestCommandSource source, @Named("t") @Suggest("anyone") String t, @Named("n") int n) {
        }
    }

    @Test
    void anOverloadForAnotherKindOfSourceSuggestsNothing() {
        imperat.registerCommand(new OverloadsForSources());

        assertThat(complete("target", "t", Map.of())).containsExactly("anyone");
        admin = true;
        assertThat(complete("target", "t", Map.of())).containsExactlyInAnyOrder("root", "anyone");
    }

    @RootCommand("rank")
    public static class Rank {

        @Execute
        public void show(TestCommandSource source, @Named("rank") @Suggest("member") String rank) {
        }

        @Execute
        @Permission("staff")
        public void showPage(
                TestCommandSource source,
                @Named("rank") @Suggest("owner") String rank,
                @Named("page") int page,
                @Flag("style") @Suggest("full") String style
        ) {
        }

        @SubCommand(value = "delete", attachTo = "<rank>")
        public void delete(TestCommandSource source, @InheritedArg @Named("rank") String rank) {
        }

        @SubCommand("rename")
        @Permission("rename")
        public void rename(TestCommandSource source, @InheritedArg @Named("rank") String rank, @Named("name") String name) {
        }
    }

    @Test
    void inheritedArgumentsSuggestWhatTheirOwnPathwayMayShow() {
        imperat.registerCommand(new Rank());

        for (String subcommand : List.of("delete", "rename")) {
            assertThat(complete("rank", List.of(subcommand), "rank", "", Map.of())).as(subcommand)
                    .containsExactlyInAnyOrder("member", "owner");
            assertThat(complete("rank", List.of(subcommand), "style", "", Map.of())).as(subcommand).containsExactly("full");
            denied.add("staff");
            assertThat(complete("rank", List.of(subcommand), "rank", "", Map.of())).as(subcommand).containsExactly("member");
            assertThat(complete("rank", List.of(subcommand), "style", "", Map.of())).as(subcommand).isEmpty();
            denied.clear();
        }
        denied.add("rename");
        assertThat(complete("rank", List.of("rename"), "rank", "", Map.of())).isEmpty();
    }

    @Test
    void permissionsAreIgnoredWhereTheCommandSaysSo() {
        imperat.registerCommand(new Vault());
        imperat.getCommand("vault").setIgnoreACPermissions(true);
        denied.addAll(List.of("vault", "open", "box"));

        assertThat(complete("vault", List.of("open"), "box", "", Map.of())).containsExactly("gold");
    }

    @Test
    void secretSubcommandsStaySecret() {
        imperat.registerCommand(new Vault());

        assertThat(complete("vault", List.of("hidden"), "box", "", Map.of())).isEmpty();
    }

    interface Admin {

    }

    @RootCommand("admin")
    public static class AdminOnly {

        @Execute
        public void run(Admin admin, @Named("target") @Suggest("root") String target) {
        }
    }

    @Test
    void handlersForAnotherKindOfSourceSuggestNothing() {
        imperat.registerCommand(new AdminOnly());

        assertThat(complete("admin", "target", Map.of())).isEmpty();
        admin = true;
        assertThat(complete("admin", "target", Map.of())).containsExactly("root");
    }

    // ---------------------------------------------------------------- the input

    @Test
    void theInputRemembersWhatIsCompleted() {
        var input = NamedArgumentInput.toComplete(List.of("sub"), Map.of("a", "1", "B", "par"), "b");

        assertThat(input).containsExactly("sub", "par");
        assertThat(input.argumentToComplete()).isEqualTo("b");
        assertThat(((NamedArgumentInput) input.copy()).argumentToComplete()).isEqualTo("b");
        assertThat(input.isRewritten()).isFalse();
        assertThat(NamedArgumentInput.of(List.of(), Map.of(), List.of()).argumentToComplete()).isNull();
        assertThatThrownBy(() -> NamedArgumentInput.toComplete(List.of(), Map.of("a", "1"), "b"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    public static final class Later implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {

        static CompletableFuture<List<String>> answer;

        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            throw new AssertionError("blocks");
        }

        @Override
        public CompletableFuture<List<String>> provideAsynchronously(
                SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> parameter
        ) {
            return answer;
        }
    }

    @RootCommand("slow")
    public static class Slow {

        @Execute
        public void run(TestCommandSource source, @Named("name") @SuggestionProvider(Later.class) String name) {
        }
    }

    @Test
    void asynchronousProvidersAreNotWaitedFor() {
        imperat.registerCommand(new Slow());
        Later.answer = new CompletableFuture<>();
        var command = imperat.getCommand("slow");

        var suggestions = command.tree().tabCompleteAsync(context(command, List.of(), "name", "b", Map.of()));

        assertThat(suggestions).isNotDone();
        Later.answer.complete(List.of("alice", "bob"));
        assertThat(suggestions).isCompletedWithValue(List.of("bob"));
    }

    private List<String> complete(String command, String argument, Map<String, String> others) {
        return complete(command, List.of(), argument, "", others);
    }

    private List<String> complete(String name, List<String> path, String argument, String text, Map<String, String> others) {
        var command = imperat.getCommand(name);
        return command.tree().tabComplete(context(command, path, argument, text, others));
    }

    private SuggestionContext<TestCommandSource> context(
            Command<TestCommandSource> command, List<String> path, String argument, String text, Map<String, String> others
    ) {
        var values = new java.util.HashMap<>(others);
        values.put(argument, text);
        return imperat.config().getContextFactory().createSuggestionContext(
                imperat, SOURCE, command, command.getName(), NamedArgumentInput.toComplete(path, values, argument));
    }
}
