package studio.mevera.imperat;

import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.Command.Choice;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.requests.restaction.interactions.AutoCompleteCallbackAction;
import net.dv8tion.jda.api.utils.data.DataArray;
import net.dv8tion.jda.api.utils.data.DataObject;
import net.dv8tion.jda.internal.JDAImpl;
import net.dv8tion.jda.internal.interactions.command.CommandAutoCompleteInteractionImpl;
import org.jetbrains.annotations.NotNull;
import org.mockito.Mockito;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * The event of a member who fills in a slash command in a private chat, read by JDA from what Discord sends. The
 * answer goes through JDA's checks, but not to Discord.
 */
final class FakeAutoComplete extends CommandAutoCompleteInteractionEvent {

    private final CompletableFuture<List<Choice>> answer = new CompletableFuture<>();
    private volatile int answers;
    private volatile boolean acknowledged;
    private volatile Throwable refusal;

    private FakeAutoComplete(JDAImpl jda, DataObject interaction) {
        super(jda, 0, new CommandAutoCompleteInteractionImpl(jda, interaction));
    }

    /**
     * @param path    the command as Discord shows it: {@code "ban"}, {@code "home set"} or {@code "admin home set"}
     * @param options what the member has entered, one of it with {@link Option#focused()}
     */
    static FakeAutoComplete of(String path, Option... options) {
        DataArray data = DataArray.empty();
        for (Option option : options) {
            data.add(DataObject.empty()
                             .put("type", option.type().getKey())
                             .put("name", option.name())
                             .put("value", option.value())
                             .put("focused", option.isFocused()));
        }
        String[] names = path.split(" ");
        for (int i = names.length - 1; i > 0; i--) {
            OptionType type = i == names.length - 1 ? OptionType.SUB_COMMAND : OptionType.SUB_COMMAND_GROUP;
            data = DataArray.empty().add(DataObject.empty().put("type", type.getKey()).put("name", names[i]).put("options", data));
        }
        JDAImpl jda = Mockito.mock(JDAImpl.class, Mockito.RETURNS_DEEP_STUBS);
        return new FakeAutoComplete(jda, DataObject.empty()
                .put("id", "1").put("token", "token").put("type", 4).put("context", "1")
                .put("channel_id", "2")
                .put("channel", DataObject.empty().put("id", "2").put("type", 1))
                .put("user", DataObject.empty().put("id", "3").put("username", "mia").put("discriminator", "0"))
                .put("authorizing_integration_owners", DataObject.empty())
                .put("data", DataObject.empty().put("id", "4").put("type", 1).put("name", names[0]).put("options", data)));
    }

    /** Another listener of the bot was faster. */
    FakeAutoComplete alreadyAnswered() {
        acknowledged = true;
        return this;
    }

    /** Discord refuses the answer. */
    FakeAutoComplete refusing(Throwable refusal) {
        this.refusal = refusal;
        return this;
    }

    List<Choice> awaitAnswer() {
        return answer.orTimeout(10, TimeUnit.SECONDS).join();
    }

    List<String> awaitNames() {
        return awaitAnswer().stream().map(Choice::getName).toList();
    }

    int answers() {
        return answers;
    }

    @Override
    public boolean isAcknowledged() {
        return acknowledged;
    }

    @Override
    public @NotNull AutoCompleteCallbackAction replyChoices(@NotNull Collection<Choice> choices) {
        super.replyChoices(choices); // throws if Discord would refuse them
        AutoCompleteCallbackAction action = Mockito.mock(AutoCompleteCallbackAction.class);
        doAnswer(call -> {
            answers++;
            if (refusal != null) {
                call.<Consumer<Throwable>>getArgument(1).accept(refusal);
            }
            return answer.complete(List.copyOf(choices));
        }).when(action).queue(any(), any());
        return action;
    }

    record Option(OptionType type, String name, Object value, boolean isFocused) {

        static Option of(OptionType type, String name, Object value) {
            return new Option(type, name, value, false);
        }

        static Option text(String name, String value) {
            return of(OptionType.STRING, name, value);
        }

        Option focused() {
            return new Option(type, name, value, true);
        }
    }
}
