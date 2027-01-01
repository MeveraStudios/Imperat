package studio.mevera.imperat;

import net.dv8tion.jda.api.events.GenericEvent;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.EventListener;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.responses.JdaResponseKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class JdaSlashCommandListener implements EventListener {

    private final JdaImperat imperat;
    private final SlashAutoCompleter<?> autoCompleter;

    JdaSlashCommandListener(JdaImperat imperat) {
        this.imperat = imperat;
        this.autoCompleter = new SlashAutoCompleter<>((JdaImperat<?>) imperat);
    }

    @Override
    public void onEvent(@NotNull GenericEvent event) {
        if (event instanceof SlashCommandInteractionEvent slashEvent) {
            handleSlashCommand(slashEvent);
        } else if (event instanceof CommandAutoCompleteInteractionEvent autoCompleteEvent) {
            autoCompleter.answer(autoCompleteEvent);
        }
    }

    private void handleSlashCommand(SlashCommandInteractionEvent event) {
        Command<JdaCommandSource> command = imperat.getCommand(event.getName());
        if (command == null) {
            return;
        }

        SlashCommandMapper.SlashMapping mapping = imperat.getSlashMapping(event.getName());
        SlashCommandMapper.Invocation invocation = mapping == null
                                                           ? null
                                                           : mapping.invocationFor(event.getSubcommandGroup(), event.getSubcommandName());

        // The first answer takes the place of this response and its visibility, so it is settled now.
        boolean repliesPrivately = invocation != null && mapping.repliesPrivately(invocation);
        event.deferReply().setEphemeral(repliesPrivately).queue();
        if (repliesPrivately) {
            event.getHook().setEphemeral(true); // also for what the command sends past its source
        }

        JdaCommandSource source = (JdaCommandSource) imperat.wrapSender(JdaCommandSource.ofSlash(event, repliesPrivately));
        if (!imperat.config().getPermissionChecker().hasPermission(source, command)) {
            imperat.config().getResponseRegistry().sendResponse(
                    JdaResponseKey.NO_PERMISSION,
                    imperat.config().getContextFactory().createContext(
                            imperat, source, command, event.getName(), ArgumentInput.empty()),
                    null);
            return;
        }

        if (invocation == null) {
            return;
        }

        imperat.executeReceived(imperat.config().getContextFactory().createContext(
                imperat, source, command, event.getName(), readOptions(event, invocation)));
    }

    /** Hands the options over by name, so no value depends on which others were filled in or on its own text. */
    private NamedArgumentInput readOptions(SlashCommandInteractionEvent event, SlashCommandMapper.Invocation invocation) {
        Map<String, String> values = new LinkedHashMap<>();
        List<String> flags = new ArrayList<>();
        List<String> positionals = new ArrayList<>();
        for (String optionName : invocation.optionOrder()) {
            OptionMapping option = event.getOption(optionName);
            FlagArgument<JdaCommandSource> flag = invocation.flags().get(optionName);
            boolean switchedOff = option != null && flag != null && flag.isSwitch() && !option.getAsBoolean();
            if (option == null || switchedOff) {
                continue;
            }

            String value = mapOption(option, invocation.limits().get(optionName));
            values.put(optionName, value);
            if (flag == null) {
                positionals.add(value);
                continue;
            }
            flags.add("-" + flag.getName());
            if (!flag.isSwitch()) {
                flags.add(value);
            }
        }

        // The same input as it would be typed; flags go first, where a greedy positional cannot swallow them.
        List<String> typedLine = new ArrayList<>(invocation.path());
        typedLine.addAll(flags);
        typedLine.addAll(positionals);
        return NamedArgumentInput.of(invocation.path(), values, typedLine);
    }

    static String mapOption(OptionMapping option, OptionLimits limits) {
        return switch (option.getType()) {
            case BOOLEAN -> Boolean.toString(option.getAsBoolean());
            case INTEGER -> limits.asDeclared(Long.toString(option.getAsLong()));
            case NUMBER -> limits.asDeclared(Double.toString(option.getAsDouble()));
            case USER -> option.getAsUser().getId();
            case ROLE -> option.getAsRole().getId();
            case CHANNEL -> option.getAsChannel().getId();
            case MENTIONABLE -> option.getAsMentionable().getId();
            case ATTACHMENT -> option.getAsAttachment().getUrl();
            default -> option.getAsString();
        };
    }
}