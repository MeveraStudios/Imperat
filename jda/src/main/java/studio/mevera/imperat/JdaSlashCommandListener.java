package studio.mevera.imperat;

import net.dv8tion.jda.api.events.GenericEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.EventListener;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class JdaSlashCommandListener implements EventListener {

    private final JdaImperat imperat;

    JdaSlashCommandListener(JdaImperat imperat) {
        this.imperat = imperat;
    }

    @Override
    public void onEvent(@NotNull GenericEvent event) {
        if (event instanceof SlashCommandInteractionEvent slashEvent) {
            handleSlashCommand(slashEvent);
        }
    }

    private void handleSlashCommand(SlashCommandInteractionEvent event) {
        Command<JdaCommandSource> command = imperat.getCommand(event.getName());
        if (command == null) {
            return;
        }

        event.deferReply().queue();

        JdaCommandSource source = (JdaCommandSource) imperat.wrapSender(event);
        if (!imperat.config().getPermissionChecker().hasPermission(
                source,
                command.getPrimaryPermission()
        )) {
            source.error("You don't have permission to use this command.");
            return;
        }

        SlashCommandMapper.SlashMapping mapping = imperat.getSlashMapping(event.getName());
        if (mapping == null) {
            return;
        }

        SlashCommandMapper.Invocation invocation = mapping.invocationFor(
                event.getSubcommandGroup(),
                event.getSubcommandName()
        );
        if (invocation == null) {
            return;
        }

        List<String> arguments = new ArrayList<>();
        for (String segment : invocation.path()) {
            if (segment.contains("-")) {
                arguments.addAll(Arrays.asList(segment.split("-")));
            } else {
                arguments.add(segment);
            }
        }
        // Flags go first, so that a greedy positional cannot swallow them.
        invocation.flags().forEach((optionName, flag) -> {
            OptionMapping option = event.getOption(optionName);
            if (option != null) {
                addFlag(arguments, flag, option);
            }
        });
        for (String optionName : invocation.optionOrder()) {
            OptionMapping option = event.getOption(optionName);
            if (option != null && !invocation.flags().containsKey(optionName)) {
                arguments.add(mapOption(option));
            }
        }

        imperat.execute(source, event.getName(), arguments.toArray(String[]::new));
    }

    /** Writes a flag option the way it is typed: {@code -name} for a switch, {@code -name value} otherwise. */
    private void addFlag(List<String> arguments, FlagArgument<JdaCommandSource> flag, OptionMapping option) {
        if (flag.isSwitch()) {
            if (option.getAsBoolean()) {
                arguments.add("-" + flag.getName());
            }
            return;
        }
        arguments.add("-" + flag.getName());
        arguments.add(quoteIfNeeded(mapOption(option)));
    }

    /** Keeps a flag value that spans several words together when the line is parsed again. */
    private static String quoteIfNeeded(String value) {
        boolean needsQuotes = value.isEmpty()
                                      || value.chars().anyMatch(Character::isWhitespace)
                                      || StringUtils.isQuoteChar(value.charAt(0));
        if (!needsQuotes) {
            return value;
        }
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private String mapOption(OptionMapping option) {
        return switch (option.getType()) {
            case BOOLEAN -> Boolean.toString(option.getAsBoolean());
            case INTEGER -> Long.toString(option.getAsLong());
            case NUMBER -> Double.toString(option.getAsDouble());
            case USER -> option.getAsUser().getId();
            case ROLE -> option.getAsRole().getId();
            case CHANNEL -> option.getAsChannel().getId();
            case MENTIONABLE -> option.getAsMentionable().getId();
            case ATTACHMENT -> option.getAsAttachment().getUrl();
            default -> option.getAsString();
        };
    }
}