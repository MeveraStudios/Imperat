package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import studio.mevera.imperat.annotations.base.AnnotationFactory;
import studio.mevera.imperat.annotations.types.DefaultPermissions;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ExternalSubCommand;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.placeholders.Placeholder;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/** Which members Discord shows a command to. */
@DisplayName("Default permissions")
final class DefaultPermissionsTest {

    private static final DefaultMemberPermissions PURGERS = DefaultMemberPermissions.enabledFor(Permission.MESSAGE_MANAGE);

    private final SlashInvoker invoker = new SlashInvoker();

    private DefaultMemberPermissions permissionsOf(String command) {
        return permissionsOf(invoker, command);
    }

    private static DefaultMemberPermissions permissionsOf(SlashInvoker invoker, String command) {
        invoker.awaitMapping(command);
        return invoker.imperat().getSlashMapping(command).commandData().getDefaultPermissions();
    }

    // ---------------------------------------------------------------- where the annotation counts

    @Test
    void aCommandWithoutTheAnnotationIsForEveryone() {
        invoker.register("free", new Free());

        assertThat(permissionsOf("free")).isEqualTo(DefaultMemberPermissions.ENABLED);
    }

    @Test
    void theClassOfARootCommandDecidesForAllItsSubcommands() {
        invoker.register("mod", new Mod());

        assertThat(permissionsOf("mod"))
                .isEqualTo(DefaultMemberPermissions.enabledFor(Permission.KICK_MEMBERS, Permission.BAN_MEMBERS));
    }

    @Test
    void discordIsToldThePermissions() {
        JDA jda = SlashInvoker.jda();
        new SlashInvoker(JdaImperat.builder(jda)).register("purge", new Purge());

        String expected = Long.toString(Permission.MESSAGE_MANAGE.getRawValue());
        verify(jda.updateCommands(), timeout(5000)).addCommands(argThat((Collection<CommandData> commands) -> commands != null
                && commands.stream().anyMatch(data -> data.toData().getString("default_member_permissions", "").equals(expected))));
    }

    @Test
    void administratorsOnly() {
        invoker.register("setup", new Setup()).register("noone", new NoPermissions());

        assertThat(permissionsOf("setup").getPermissionsRaw()).isEqualTo(Permission.ADMINISTRATOR.getRawValue());
        assertThat(permissionsOf("noone")).as("JDA alone would take no permissions for everyone")
                .isEqualTo(DefaultMemberPermissions.DISABLED);
    }

    @Test
    void theMethodOfARootCommandDecidesForItAlone() {
        invoker.register("wipe", new RootMethods()).register("look", new Object() {
            @RootCommand("look")
            public void look(JdaCommandSource source) {
            }
        });

        assertThat(permissionsOf("wipe")).isEqualTo(PURGERS);
        assertThat(permissionsOf("info")).isEqualTo(DefaultMemberPermissions.ENABLED);
    }

    @Test
    void aClassThatIsNoCommandDecidesForTheRootCommandsInIt() {
        invoker.register("clear", new Container());

        assertThat(permissionsOf("clear")).isEqualTo(PURGERS);
        assertThat(permissionsOf("channel")).as("a command with literals").isEqualTo(PURGERS);
        assertThat(permissionsOf("server")).as("nearer to the command").isEqualTo(DefaultMemberPermissions.DISABLED);
    }

    @Test
    void aPathwayWithoutLiteralsIsARootCommand() {
        invoker.register("drop", new Object() {
            @PathwayCommand("drop <amount>")
            @DefaultPermissions(Permission.MESSAGE_MANAGE)
            public void drop(JdaCommandSource source, @Named("amount") int amount) {
            }
        });

        assertThat(permissionsOf("drop")).isEqualTo(PURGERS);
    }

    @Test
    void aRootCommandInsideAnotherOneHasItsOwnPermissions() {
        invoker.register("outer", new Outer());

        assertThat(permissionsOf("outer")).isEqualTo(PURGERS);
        assertThat(permissionsOf("inner")).isEqualTo(DefaultMemberPermissions.ENABLED);
        assertThat(permissionsOf("method")).isEqualTo(DefaultMemberPermissions.ENABLED);
    }

    @Test
    void aPathwayOfAnotherRootCommandHasItsOwnPermissions() {
        invoker.register("kick", new Kick());

        assertThat(permissionsOf("kick")).isEqualTo(DefaultMemberPermissions.enabledFor(Permission.KICK_MEMBERS));
        assertThat(permissionsOf("report")).isEqualTo(DefaultMemberPermissions.ENABLED);
        assertThat(permissionsOf("quickreport")).as("its shortcut").isEqualTo(DefaultMemberPermissions.ENABLED);
    }

    @Test
    void aClassCanExtendACommandThatHasOtherPermissions() {
        invoker.register("clear", new Container()).register("lister", new ChannelLister());

        assertThat(permissionsOf("lister")).isEqualTo(DefaultMemberPermissions.enabledFor(Permission.ADMINISTRATOR));
        assertThat(permissionsOf("channel")).isEqualTo(PURGERS);
    }

    @Test
    void theClassOfACommandDecidesForItsPathwaysByAnyOfItsNames() {
        var placeholder = Placeholder.builder("mute").resolver(id -> "mute").build();
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).placeholder(placeholder));
        invoker.register("mute", new Mute());

        assertThat(permissionsOf(invoker, "mute")).isEqualTo(PURGERS);
    }

    @Test
    void aShortcutIsHiddenLikeItsCommand() {
        invoker.register("mod", new Mod());

        assertThat(permissionsOf("modban")).isEqualTo(permissionsOf("mod"));
    }

    @Test
    void anAnnotationReplacerCanProvideIt() {
        invoker.imperat().registerAnnotationReplacer(Moderation.class, (element, moderation) -> List.of(
                AnnotationFactory.create(DefaultPermissions.class, "value", new Permission[]{Permission.MESSAGE_MANAGE})));
        invoker.register("sweep", new Sweep());

        assertThat(permissionsOf("sweep")).isEqualTo(PURGERS);
    }

    // ---------------------------------------------------------------- the config

    @Test
    void theConfigDecidesForCommandsWithoutTheAnnotation() {
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).defaultPermissions(
                name -> name.equals("free") ? null : DefaultMemberPermissions.DISABLED));
        invoker.register(Command.create(invoker.imperat(), "built").build())
                .register("free", new Free())
                .register("purge", new Purge());

        assertThat(permissionsOf(invoker, "built")).isEqualTo(DefaultMemberPermissions.DISABLED);
        assertThat(permissionsOf(invoker, "free")).isEqualTo(DefaultMemberPermissions.ENABLED);
        assertThat(permissionsOf(invoker, "purge")).isEqualTo(PURGERS);
    }

    @Test
    void theConfigDecidesForAShortcutByTheNameOfItsCommand() {
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).defaultPermissions(
                name -> name.equals("vote") ? PURGERS : null)).register("vote", new Vote());

        assertThat(permissionsOf(invoker, "quickvote")).isEqualTo(PURGERS);
    }

    // ---------------------------------------------------------------- where Discord has no such setting

    static Stream<Object> misplaced() {
        return Stream.of(new OnSubcommandMethod(), new OnSubcommandClass(), new OnClassOfOtherSubcommand(),
                new OnExternalSubcommand(), new OnExecute(), new OnLiteral(), new InconsistentParts());
    }

    @ParameterizedTest
    @MethodSource("misplaced")
    void elsewhereTheRegistrationFails(Object command) {
        invoker.register("free", new Free());

        assertThatThrownBy(() -> invoker.imperat().registerCommand(command))
                .hasStackTraceContaining("@DefaultPermissions on ")
                .hasStackTraceContaining("/misplaced");

        assertThat(invoker.imperat().getCommand("misplaced")).isNull();
        invoker.register("purge", new Purge()); // is still sent to Discord
    }

    // ---------------------------------------------------------------- commands

    @RootCommand("free")
    public static final class Free {

        @Execute
        public void free(JdaCommandSource source) {
        }
    }

    @RootCommand("purge")
    @DefaultPermissions(Permission.MESSAGE_MANAGE)
    public static final class Purge {

        @Execute
        public void purge(JdaCommandSource source) {
        }
    }

    @RootCommand("setup")
    @DefaultPermissions(Permission.ADMINISTRATOR)
    public static final class Setup {

        @Execute
        public void setup(JdaCommandSource source) {
        }
    }

    @RootCommand("noone")
    @DefaultPermissions({})
    public static final class NoPermissions {

        @Execute
        public void setup(JdaCommandSource source) {
        }
    }

    /** Has no method of its own. */
    @RootCommand("mod")
    @DefaultPermissions({Permission.KICK_MEMBERS, Permission.BAN_MEMBERS})
    public static final class Mod {

        @SubCommand("member")
        public static final class Member {

            @SubCommand("ban")
            @Shortcut("modban")
            public void ban(JdaCommandSource source, @Named("name") String name) {
            }
        }
    }

    @RootCommand("kick")
    @DefaultPermissions(Permission.KICK_MEMBERS)
    public static final class Kick {

        @Execute
        public void kick(JdaCommandSource source) {
        }

        @PathwayCommand("report <name>")
        @Shortcut("quickreport")
        public void report(JdaCommandSource source, @Named("name") String name) {
        }
    }

    @RootCommand("lister")
    @DefaultPermissions(Permission.ADMINISTRATOR)
    public static final class ChannelLister {

        @Execute
        public void lister(JdaCommandSource source) {
        }

        @PathwayCommand("channel list")
        public void list(JdaCommandSource source) {
        }
    }

    /** Has no pathways but those of {@code @PathwayCommand}. */
    @RootCommand({"%mute%", "silence"})
    @DefaultPermissions(Permission.MESSAGE_MANAGE)
    public static final class Mute {

        @PathwayCommand("silence member <name>")
        public void member(JdaCommandSource source, @Named("name") String name) {
        }
    }

    @RootCommand("vote")
    public static final class Vote {

        @SubCommand("quick")
        @Shortcut("quickvote")
        public void quick(JdaCommandSource source) {
        }
    }

    public static final class RootMethods {

        @RootCommand("wipe")
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public void wipe(JdaCommandSource source) {
        }

        @RootCommand("info")
        public void info(JdaCommandSource source) {
        }
    }

    @DefaultPermissions(Permission.MESSAGE_MANAGE)
    public static final class Container {

        @RootCommand("clear")
        public void clear(JdaCommandSource source) {
        }

        @PathwayCommand("channel delete <name>")
        public void delete(JdaCommandSource source, @Named("name") String name) {
        }

        @PathwayCommand("channel create <name>")
        public void create(JdaCommandSource source, @Named("name") String name) {
        }

        @RootCommand("server")
        @DefaultPermissions({})
        public static final class Server {

            @Execute
            public void server(JdaCommandSource source) {
            }
        }
    }

    @RootCommand("outer")
    @DefaultPermissions(Permission.MESSAGE_MANAGE)
    public static final class Outer {

        @Execute
        public void outer(JdaCommandSource source) {
        }

        @RootCommand("method")
        public void method(JdaCommandSource source) {
        }

        @RootCommand("inner")
        public static final class Inner {

            @Execute
            public void inner(JdaCommandSource source) {
            }
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    public @interface Moderation {
    }

    @RootCommand("sweep")
    @Moderation
    public static final class Sweep {

        @Execute
        public void sweep(JdaCommandSource source) {
        }
    }

    @RootCommand("misplaced")
    public static final class OnSubcommandMethod {

        @SubCommand("sub")
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public void sub(JdaCommandSource source) {
        }
    }

    @RootCommand("misplaced")
    @DefaultPermissions(Permission.MESSAGE_MANAGE)
    public static final class OnSubcommandClass {

        @SubCommand("sub")
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public static final class Sub {

            @SubCommand("deep")
            public void deep(JdaCommandSource source) {
            }
        }
    }

    @RootCommand("other")
    public static final class OnClassOfOtherSubcommand {

        @SubCommand("sub")
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public static final class Sub {

            @PathwayCommand("misplaced <name>")
            public void member(JdaCommandSource source, @Named("name") String name) {
            }
        }
    }

    @RootCommand("misplaced")
    @ExternalSubCommand(External.class)
    public static final class OnExternalSubcommand {
    }

    @SubCommand("external")
    @DefaultPermissions(Permission.MESSAGE_MANAGE)
    public static final class External {

        @Execute
        public void external(JdaCommandSource source) {
        }
    }

    @RootCommand("misplaced")
    public static final class OnExecute {

        @Execute
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public void execute(JdaCommandSource source) {
        }
    }

    public static final class OnLiteral {

        @PathwayCommand("misplaced <name> delete")
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public void delete(JdaCommandSource source, @Named("name") String name) {
        }
    }

    public static final class InconsistentParts {

        @PathwayCommand("misplaced <name>")
        @DefaultPermissions(Permission.MESSAGE_MANAGE)
        public void one(JdaCommandSource source, @Named("name") String name) {
        }

        @PathwayCommand("misplaced <name> <amount>")
        @DefaultPermissions(Permission.ADMINISTRATOR)
        public void two(JdaCommandSource source, @Named("name") String name, @Named("amount") int amount) {
        }
    }
}
