package studio.mevera.imperat.type;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.JdaCommandSource;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.exception.JdaArgumentParseException;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

final class UserArgumentTest {

    private static final long ID = 123456789012345678L;

    private JDA jda;
    private JdaCommandSource source;
    private CommandContext<JdaCommandSource> context;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        jda = mock(JDA.class, RETURNS_DEEP_STUBS);
        source = mock(JdaCommandSource.class);
        when(source.origin()).thenReturn(mock(net.dv8tion.jda.api.events.message.MessageReceivedEvent.class));
        context = mock(CommandContext.class);
        when(context.source()).thenReturn(source);
    }

    @Test
    void aUserTheCommandCarriesNeedsNoFetch() throws Exception {
        User mentioned = mock(User.class);
        when(source.findUser(ID)).thenReturn(mentioned);

        assertThat(new UserArgument(jda).parse(context, null, "<@" + ID + ">")).isSameAs(mentioned);
        verify(jda, never()).retrieveUserById(ID);
    }

    @Test
    void anIdOfAnUncachedUserIsFetchedFromDiscord() throws Exception {
        User left = mock(User.class);
        when(jda.retrieveUserById(ID).submit()).thenReturn(CompletableFuture.completedFuture(left));

        assertThat(new UserArgument(jda).parse(context, null, String.valueOf(ID))).isSameAs(left);
    }

    @Test
    void anIdDiscordDoesNotKnowIsAnUnknownUser() {
        when(jda.retrieveUserById(ID).submit())
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Unknown User")));

        assertThatThrownBy(() -> new UserArgument(jda).parse(context, null, String.valueOf(ID)))
                .isInstanceOf(JdaArgumentParseException.class);
    }
}
