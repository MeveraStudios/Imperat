package studio.mevera.imperat;

import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.exception.UnknownCommandException;
import studio.mevera.imperat.providers.CommandSourceMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.util.NoSuchElementException;

/**
 * Runs commands read line by line from an {@link InputStream}, such as {@link System#in}.
 *
 * <p>The stream belongs to the caller: Imperat never closes it and never reads past the line it
 * runs, so commands and the application can read the rest of it themselves.</p>
 *
 * <pre>{@code
 * boolean open = true;
 * while (open) {
 *     try {
 *         open = imperat.executeNextLine(ConsoleLogger.SYSTEM);
 *     } catch (UnknownCommandException ex) {
 *         ConsoleLogger.SYSTEM.error(ex.getMessage());
 *     }
 * }
 * }</pre>
 */
public final class CommandLineImperat<S extends ConsoleCommandSource> extends BaseImperat<S> {

    private final Object readLock = new Object();
    private InputStream input;

    CommandLineImperat(InputStream inputStream, ImperatConfig<S> config) {
        super(config);
        this.input = inputStream;
    }

    public static CommandLineConfigBuilder<ConsoleCommandSource> builder(InputStream inputStream) {
        return new CommandLineConfigBuilder<>(inputStream, ConsoleCommandSource.class, CommandSourceMapper.identity());
    }

    public static <S extends ConsoleCommandSource> CommandLineConfigBuilder<S> builder(
            InputStream inputStream, Class<S> sourceClass, CommandSourceMapper<ConsoleCommandSource, S> mapper
    ) {
        return new CommandLineConfigBuilder<>(inputStream, sourceClass, mapper);
    }

    @Override
    public InputStream getPlatform() {
        return input;
    }

    @Override
    public void shutdownPlatform() {
        input = null;
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        ConsoleCommandSource platform = new ConsoleCommandSource(ConsoleLogger.SYSTEM);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S wrapSender(Object sender) {
        ConsoleCommandSource platform = new ConsoleCommandSource((ConsoleLogger) sender);
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    /**
     * Reads the next line of the input and runs it. Can be called any number of times, each call
     * takes exactly one line. See {@link #executeNextLine(ConsoleLogger)} for how a line is read,
     * and to read until the input ends.
     *
     * @param consoleLogger receives the messages of the command
     * @throws NoSuchElementException if the input has ended
     * @throws UnknownCommandException if the line names no registered command
     * @throws UncheckedIOException if the input cannot be read
     */
    public void execute(ConsoleLogger consoleLogger) {
        if (!executeNextLine(consoleLogger)) {
            throw new NoSuchElementException("The input has ended, there is no line left to execute");
        }
    }

    /**
     * Reads the next line of the input and runs it, unless the input has ended.
     *
     * <p>Waits until the line is complete: it ends with {@code \n} or {@code \r\n}, or with the input.
     * Whitespace around the command and the
     * {@linkplain ImperatConfig#commandPrefix() command prefix} in front of it are ignored.
     * A blank line is read but runs nothing.</p>
     *
     * @param consoleLogger receives the messages of the command
     * @return whether there was a line, {@code false} once the input has ended
     * @throws UnknownCommandException if the line names no registered command; the line is used up,
     *         so the next call goes on with the one after it
     * @throws UncheckedIOException if the input cannot be read
     * @since 4.5.0
     */
    public boolean executeNextLine(ConsoleLogger consoleLogger) {
        String line = readLine();
        if (line == null) {
            return false;
        }
        String command = line.strip();
        if (!command.isEmpty()) {
            super.execute(wrapSender(consoleLogger), withoutPrefix(command));
        }
        return true;
    }

    /**
     * Reads byte by byte: a buffering reader would take more than one line from the stream, and
     * whoever reads the stream next would miss them.
     *
     * @return the next line, or {@code null} if the input has ended
     */
    private @Nullable String readLine() {
        InputStream source = input;
        if (source == null) {
            return null;
        }
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        synchronized (readLock) {
            try {
                int next = source.read();
                if (next == -1) {
                    return null;
                }
                while (next != -1 && next != '\n') {
                    line.write(next);
                    next = source.read();
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return line.toString(Charset.defaultCharset());
    }

    private String withoutPrefix(String command) {
        String prefix = config().commandPrefix();
        if (prefix == null) {
            return command;
        }
        int space = command.indexOf(' ');
        String label = space < 0 ? command : command.substring(0, space);
        boolean prefixed = command.startsWith(prefix) && command.length() > prefix.length();
        // The prefix can also be part of a command's own name.
        return prefixed && getCommand(label) == null ? command.substring(prefix.length()).stripLeading() : command;
    }

    @Deprecated
    public void execute(OutputStream outputStream) {
        execute(ConsoleLogger.SYSTEM);
    }

    /**
     * {@link #execute(ConsoleLogger)} with {@link ConsoleLogger#SYSTEM}.
     */
    public void execute() {
        execute(ConsoleLogger.SYSTEM);
    }
}
