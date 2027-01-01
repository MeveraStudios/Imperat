package studio.mevera.imperat;

import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Message.MessageFlag;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.requests.restaction.WebhookMessageCreateAction;
import net.dv8tion.jda.api.requests.restaction.WebhookMessageDeleteAction;
import net.dv8tion.jda.api.requests.restaction.WebhookMessageEditAction;
import net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * A mocked slash command event that shows messages like Discord does: the first follow-up of a deferred
 * response takes the place of the "thinking…" message, and with it its visibility.
 */
final class FakeInteraction {

    private final SlashCommandInteractionEvent event =
            Mockito.mock(SlashCommandInteractionEvent.class, Mockito.RETURNS_DEEP_STUBS);
    private final InteractionHook hook = Mockito.mock(InteractionHook.class);
    private final AtomicBoolean acknowledged = new AtomicBoolean();

    private final List<String> requests = new ArrayList<>();
    private final List<Request> unanswered = new ArrayList<>();
    private final Set<String> refused = new HashSet<>();
    private boolean holding;
    private boolean hookIsEphemeral;

    private final List<Shown> channel = new ArrayList<>();
    private Shown original;

    FakeInteraction() {
        when(event.isAcknowledged()).thenAnswer(call -> acknowledged.get());
        when(event.getHook()).thenReturn(hook);
        when(event.deferReply()).thenAnswer(call -> acknowledgement("defer", "", true));
        when(event.reply(anyString())).thenAnswer(call -> acknowledgement("respond ", valid(call.getArgument(0)), false));
        when(event.reply(any(MessageCreateData.class))).thenAnswer(
                call -> acknowledgement("respond ", call.<MessageCreateData>getArgument(0).getContent(), false));

        when(hook.sendMessage(anyString())).thenAnswer(call -> followUp(valid(call.getArgument(0))));
        when(hook.sendMessage(any(MessageCreateData.class))).thenAnswer(
                call -> followUp(call.<MessageCreateData>getArgument(0).getContent()));
        when(hook.editOriginal(anyString())).thenAnswer(call -> action(WebhookMessageEditAction.class,
                "edit original " + call.getArgument(0), () -> requireOriginal().fill(call.getArgument(0))));
        when(hook.retrieveOriginal()).thenAnswer(call -> action(RestAction.class, "get original", () -> requireOriginal().message()));
        when(hook.setEphemeral(anyBoolean())).thenAnswer(call -> {
            hookIsEphemeral = call.getArgument(0);
            return hook;
        });
        when(hook.deleteOriginal()).thenAnswer(call -> action(WebhookMessageDeleteAction.class, "delete original", () -> {
            channel.remove(requireOriginal());
            original = null;
            return null;
        }));
    }

    /** An interaction the way the slash command listener hands it on. */
    static FakeInteraction deferred() {
        var interaction = new FakeInteraction();
        interaction.event.deferReply().queue();
        return interaction;
    }

    SlashCommandInteractionEvent event() {
        return event;
    }

    /** Every request in the order JDA was asked for it. */
    synchronized List<String> requests() {
        return List.copyOf(requests);
    }

    /** What the channel shows, as {@code "public hello"} or {@code "private hello"}. */
    synchronized List<String> channel() {
        return channel.stream().map(Shown::toString).toList();
    }

    /** Discord refuses this request from now on. */
    synchronized FakeInteraction refuse(String request) {
        refused.add(request);
        return this;
    }

    /** Leaves every request unanswered until {@link #answerAll()}. */
    synchronized FakeInteraction hold() {
        holding = true;
        return this;
    }

    /**
     * Answers the held requests and those they lead to. JDA only keeps requests of the same kind in order, so
     * follow-ups overtake everything else here.
     */
    synchronized void answerAll() {
        while (!unanswered.isEmpty()) {
            Request next = unanswered.stream().min(Comparator.comparingInt(Request::rank)).orElseThrow();
            unanswered.remove(next);
            next.answer().run();
        }
    }

    // ---------------------------------------------------------------- requests

    private ReplyCallbackAction acknowledgement(String request, String text, boolean thinking) {
        var ephemeral = new AtomicBoolean();
        ReplyCallbackAction action = action(ReplyCallbackAction.class, request + text, () -> {
            original = new Shown(text, ephemeral.get(), thinking);
            channel.add(original);
            return hook;
        });
        when(action.setEphemeral(anyBoolean())).thenAnswer(call -> {
            ephemeral.set(call.getArgument(0));
            return action;
        });
        return action;
    }

    @SuppressWarnings("unchecked")
    private WebhookMessageCreateAction<Message> followUp(String text) {
        var ephemeral = new AtomicBoolean(hookIsEphemeral);
        WebhookMessageCreateAction<Message> action = action(WebhookMessageCreateAction.class, "send " + text, () -> {
            if (original != null && original.thinking) {
                return original.fill(text);
            }
            channel.add(new Shown(text, ephemeral.get(), false));
            return channel.get(channel.size() - 1).message();
        });
        when(action.setEphemeral(anyBoolean())).thenAnswer(call -> {
            ephemeral.set(call.getArgument(0));
            return action;
        });
        return action;
    }

    @SuppressWarnings("unchecked")
    private <A extends RestAction<?>> A action(Class<A> type, String request, Supplier<Object> effect) {
        A action = Mockito.mock(type);
        when(((RestAction<Object>) action).submit()).thenAnswer(call -> submit(request, effect));
        doAnswer(call -> submit(request, effect).whenComplete((result, failure) -> {
            if (failure != null) {
                RestAction.getDefaultFailure().accept(failure);
            }
        })).when(action).queue();
        return action;
    }

    private synchronized CompletableFuture<Object> submit(String name, Supplier<Object> effect) {
        var response = new CompletableFuture<>();
        boolean acknowledges = name.startsWith("defer") || name.startsWith("respond ");
        if (acknowledges && acknowledged.getAndSet(true)) {
            response.completeExceptionally(new IllegalStateException("already acknowledged"));
            return response;
        }
        requests.add(name);
        Runnable answer = () -> {
            if (response.isCancelled()) {
                return; // JDA does not send it anymore
            }
            Object result;
            try {
                if (refused.contains(name)) {
                    throw new Refused(name);
                }
                result = effect.get();
            } catch (Refused | ErrorResponseException failure) {
                response.completeExceptionally(failure);
                return;
            }
            response.complete(result);
        };
        if (holding) {
            unanswered.add(new Request(acknowledges ? 0 : name.startsWith("send ") ? 1 : 2, answer));
        } else {
            answer.run();
        }
        return response;
    }

    /** JDA checks a text before it sends anything. */
    private static String valid(String text) {
        return MessageCreateData.fromContent(text).getContent();
    }

    private Shown requireOriginal() {
        if (original == null) {
            ErrorResponseException unknown = Mockito.mock(ErrorResponseException.class);
            when(unknown.getErrorResponse()).thenReturn(ErrorResponse.UNKNOWN_MESSAGE);
            throw unknown;
        }
        return original;
    }

    private record Request(int rank, Runnable answer) {

    }

    /** What Discord answers to a request it does not carry out. */
    static final class Refused extends RuntimeException {

        Refused(String message) {
            super(message);
        }
    }

    private static final class Shown {

        private final boolean ephemeral;
        private String text;
        private boolean thinking;

        private Shown(String text, boolean ephemeral, boolean thinking) {
            this.text = text;
            this.ephemeral = ephemeral;
            this.thinking = thinking;
        }

        private Message fill(String text) {
            this.text = text;
            this.thinking = false;
            return message();
        }

        private Message message() {
            var flags = EnumSet.noneOf(MessageFlag.class);
            if (thinking) {
                flags.add(MessageFlag.LOADING);
            }
            if (ephemeral) {
                flags.add(MessageFlag.EPHEMERAL);
            }
            Message message = Mockito.mock(Message.class);
            when(message.getFlags()).thenReturn(flags);
            when(message.getContentRaw()).thenReturn(text);
            return message;
        }

        @Override
        public String toString() {
            return (ephemeral ? "private " : "public ") + (thinking ? "thinking…" : text);
        }
    }
}
