package studio.mevera.imperat.processor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** What javac made of some sources: its messages, and the classes if there was no error. */
final class Compilation {

    private static final JavaCompiler JAVAC = ToolProvider.getSystemJavaCompiler();

    private final List<Diagnostic<? extends JavaFileObject>> diagnostics;
    private final ClassLoader classes;

    private Compilation(List<Diagnostic<? extends JavaFileObject>> diagnostics, ClassLoader classes) {
        this.diagnostics = diagnostics;
        this.classes = classes;
    }

    /** Compiles one source file named {@code Commands.java} without any processor. */
    static Compilation withoutProcessor(String source) {
        return compile(List.of(file("Commands", source)), List.of(), "-proc:none", "-parameters");
    }

    /** Compiles one source file named {@code Commands.java} with the processor. */
    static Compilation of(String source, String... options) {
        return compile(List.of(file("Commands", source)), List.of(new ImperatProcessor()),
                Stream.concat(Stream.of("-parameters"), Stream.of(options)).toArray(String[]::new));
    }

    static Compilation compile(Collection<? extends JavaFileObject> sources, List<? extends Processor> processors, String... options) {
        DiagnosticCollector<JavaFileObject> messages = new DiagnosticCollector<>();
        Map<String, ByteArrayOutputStream> output = new HashMap<>();
        Map<String, JavaFileObject> generated = new HashMap<>();
        JavaFileManager files = new ForwardingJavaFileManager<JavaFileManager>(
                JAVAC.getStandardFileManager(messages, Locale.ROOT, null)
        ) {
            @Override
            public JavaFileObject getJavaFileForOutput(Location location, String name, JavaFileObject.Kind kind, FileObject sibling) {
                if (kind == JavaFileObject.Kind.SOURCE) {
                    return generated.computeIfAbsent(name, GeneratedSource::new);
                }
                return new SimpleJavaFileObject(uriOf(name, kind), kind) {
                    @Override
                    public OutputStream openOutputStream() {
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        output.put(name, bytes);
                        return bytes;
                    }
                };
            }
        };
        JavaCompiler.CompilationTask task = JAVAC.getTask(null, files, messages, List.of(options), null, sources);
        if (!processors.isEmpty()) {
            task.setProcessors(processors);
        }
        task.call();
        return new Compilation(new ArrayList<>(messages.getDiagnostics()), new ClassLoader(Compilation.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                ByteArrayOutputStream bytes = output.get(name);
                if (bytes == null) {
                    throw new ClassNotFoundException(name);
                }
                return defineClass(name, bytes.toByteArray(), 0, bytes.size());
            }
        });
    }

    static JavaFileObject file(String name, String source) {
        return new SimpleJavaFileObject(uriOf(name, JavaFileObject.Kind.SOURCE), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
    }

    private static URI uriOf(String name, JavaFileObject.Kind kind) {
        return URI.create("memory:///" + name.replace('.', '/') + kind.extension);
    }

    List<Diagnostic<? extends JavaFileObject>> errors() {
        return diagnostics.stream().filter(message -> message.getKind() == Diagnostic.Kind.ERROR).toList();
    }

    List<Diagnostic<? extends JavaFileObject>> warnings() {
        return diagnostics.stream().filter(message -> message.getKind() == Diagnostic.Kind.WARNING).toList();
    }

    List<Diagnostic<? extends JavaFileObject>> problems() {
        return Stream.concat(errors().stream(), warnings().stream()).toList();
    }

    /** A new instance of a compiled class. */
    Object create(String name) {
        try {
            return classes.loadClass(name).getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError("Cannot create " + name + ", javac reported " + diagnostics, ex);
        }
    }

    private static final class GeneratedSource extends SimpleJavaFileObject {

        private final ByteArrayOutputStream content = new ByteArrayOutputStream();

        private GeneratedSource(String name) {
            super(uriOf(name, Kind.SOURCE), Kind.SOURCE);
        }

        @Override
        public OutputStream openOutputStream() {
            return content;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) throws IOException {
            return content.toString(java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
