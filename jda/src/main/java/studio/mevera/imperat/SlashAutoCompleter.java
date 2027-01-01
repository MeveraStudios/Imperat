package studio.mevera.imperat;

import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.exceptions.ErrorHandler;
import net.dv8tion.jda.api.interactions.AutoCompleteQuery;
import net.dv8tion.jda.api.interactions.commands.Command.Choice;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.requests.ErrorResponse;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.suggestions.AutoCompleter;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.suggestions.SuggestionTasks;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Answers Discord when a member fills in an option that has suggestions, with what the command's
 * {@link AutoCompleter} finds for it. All of that happens on the suggestion executor of the configuration. Unless the
 * bot wants it otherwise, that is not the thread that received the event.
 */
final class SlashAutoCompleter<S extends JdaCommandSource> {

    /** Discord waits for 3 seconds, and the answer has to get there. */
    private static final long TIMEOUT_MILLIS = 2500;

    private final JdaImperat<S> imperat;

    SlashAutoCompleter(JdaImperat<S> imperat) {
        this.imperat = imperat;
    }

    /** Does nothing if the command is not one of Imperat's, as another listener of the bot may answer then. */
    void answer(CommandAutoCompleteInteractionEvent event) {
        Command<S> command = imperat.getCommand(event.getName());
        if (command == null) {
            return;
        }
        SuggestionTasks.start(imperat.config(), () -> suggest(event, command))
                .thenCompose(Function.identity())
                .exceptionally(this::printed)
                // An empty list ends the loading animation. What a provider finds later is of no use anymore.
                .completeOnTimeout(List.of(), TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                .thenAccept(suggestions -> reply(event, suggestions))
                .exceptionally(failure -> {
                    printed(failure);
                    return null;
                });
    }

    private CompletableFuture<List<Suggestion>> suggest(CommandAutoCompleteInteractionEvent event, Command<S> command) {
        SlashCommandMapper.SlashMapping mapping = imperat.getSlashMapping(event.getName());
        SlashCommandMapper.Invocation invocation = mapping == null
                                                           ? null
                                                           : mapping.invocationFor(event.getSubcommandGroup(), event.getSubcommandName());
        String focused = event.getFocusedOption().getName();
        if (invocation == null || !invocation.optionOrder().contains(focused)) {
            return CompletableFuture.completedFuture(List.of()); // Discord still shows an older form of the command.
        }

        SuggestionContext<S> context = imperat.config().getContextFactory().createSuggestionContext(
                imperat, imperat.wrapSender(event), command, event.getName(),
                NamedArgumentInput.toComplete(invocation.path(), readOptions(event, invocation), focused));
        CompletableFuture<List<Suggestion>> suggestions;
        try {
            suggestions = command.autoCompleter().autoCompleteWithTooltips(context);
        } catch (RuntimeException failure) {
            suggestions = CompletableFuture.failedFuture(failure);
        }
        return suggestions.exceptionally(failure -> {
            imperat.config().handleExecutionError(failure, context, AutoCompleter.class, "autoCompleteWithTooltips(context)");
            return List.of();
        });
    }

    /** The text of every option the member has entered something for, including the one that is filled in right now. */
    private static Map<String, String> readOptions(
            CommandAutoCompleteInteractionEvent event,
            SlashCommandMapper.Invocation invocation
    ) {
        AutoCompleteQuery focused = event.getFocusedOption();
        Map<String, String> values = new LinkedHashMap<>();
        for (String name : invocation.optionOrder()) {
            OptionMapping option = event.getOption(name);
            if (name.equals(focused.getName())) {
                values.put(name, focused.getValue());
            } else if (option != null) {
                String value = textOf(option, invocation.limits().get(name));
                FlagArgument<JdaCommandSource> flag = invocation.flags().get(name);
                if (flag == null || !flag.isSwitch() || Boolean.parseBoolean(value)) {
                    values.put(name, value);
                }
            }
        }
        return values;
    }

    /** The same text as in the finished command. Until then, Discord only sends the ID of a user, role or channel. */
    private static String textOf(OptionMapping option, OptionLimits limits) {
        return switch (option.getType()) {
            case BOOLEAN -> JdaSlashCommandListener.mapOption(option, limits);
            case INTEGER, NUMBER -> {
                try {
                    yield JdaSlashCommandListener.mapOption(option, limits);
                } catch (NumberFormatException unfinished) {
                    yield option.getAsString();
                }
            }
            default -> option.getAsString();
        };
    }

    private static void reply(CommandAutoCompleteInteractionEvent event, List<Suggestion> suggestions) {
        if (event.isAcknowledged()) {
            return;
        }
        event.replyChoices(toChoices(suggestions, event.getFocusedOption().getType()))
                .queue(null, new ErrorHandler().ignore(ErrorResponse.UNKNOWN_INTERACTION)); // too late after all
    }

    /** The suggestions that Discord can show for an option. One that it cannot show would make it refuse all of them. */
    static List<Choice> toChoices(List<Suggestion> suggestions, OptionType type) {
        List<Choice> choices = new ArrayList<>();
        Set<Object> values = new HashSet<>();
        for (Suggestion suggestion : suggestions) {
            if (choices.size() == OptionData.MAX_CHOICES) {
                break;
            }
            if (suggestion == null || suggestion.value().isBlank() || suggestion.value().length() > OptionData.MAX_CHOICE_NAME_LENGTH) {
                continue;
            }
            String text = suggestion.value();
            Object value = type == OptionType.STRING ? text : OptionLimits.toNumber(text, type);
            // Two choices whose names differ only in upper and lower case look the same to Discord.
            if (value != null && values.add(value instanceof String ? text.toLowerCase(Locale.ROOT) : value)) {
                String name = nameOf(suggestion);
                choices.add(value instanceof Long integer ? new Choice(name, integer)
                                    : value instanceof Double number ? new Choice(name, number)
                                    : new Choice(name, text));
            }
        }
        return choices;
    }

    /** The tooltip has no place of its own, so the name of the choice says it. Only the value reaches the command. */
    private static String nameOf(Suggestion suggestion) {
        if (!suggestion.hasTooltip()) {
            return suggestion.value();
        }
        String name = suggestion.value() + " - " + suggestion.tooltip().strip();
        if (name.length() <= OptionData.MAX_CHOICE_NAME_LENGTH) {
            return name;
        }
        int end = OptionData.MAX_CHOICE_NAME_LENGTH - 1;
        // Not in the middle of an emoji.
        return name.substring(0, Character.isHighSurrogate(name.charAt(end - 1)) ? end - 1 : end).stripTrailing() + "…";
    }

    private List<Suggestion> printed(Throwable failure) {
        imperat.config().getThrowablePrinter().print(failure);
        return List.of();
    }
}
