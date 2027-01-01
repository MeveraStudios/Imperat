package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.ImperatBootstrap;
import studio.mevera.imperat.backend.capability.impl.ModernPaperRegistration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;

/**
 * Whether the older Paper versions of the modern backend have everything it refers to. The module is compiled against
 * a newer API, so the compiler does not notice a class or a method that these servers lack.
 */
class ModernBackendLinkageTest {

    /** What a plugin loads on modern Paper. The other backends are only loaded where they are used. */
    private static final List<Class<?>> ENTRY_POINTS =
            List.of(BukkitImperat.class, BukkitConfigBuilder.class, ImperatBootstrap.class, ModernPaperRegistration.class);
    private static final List<String> SERVER_PACKAGES =
            List.of("org/bukkit/", "io/papermc/", "com/destroystokyo/", "com/mojang/brigadier/");

    @ParameterizedTest(name = "Paper {0}")
    @ValueSource(strings = {"1.20.6", "1.21", "1.21.1", "1.21.3"})
    void theApiHasEverythingTheBackendRefersTo(String paperVersion) throws IOException {
        try (var api = new PaperApi(System.getProperty("paperApi." + paperVersion))) {
            Set<String> visited = new HashSet<>();
            Set<String> missing = new TreeSet<>();
            Queue<String> imperatClasses = new ArrayDeque<>(ENTRY_POINTS.stream().map(type -> type.getName().replace('.', '/')).toList());
            while (!imperatClasses.isEmpty()) {
                String imperatClass = imperatClasses.remove();
                if (!visited.add(imperatClass)) {
                    continue;
                }
                var references = References.of(imperatClass);
                references.classes.stream().filter(name -> name.startsWith("studio/mevera/imperat/")).forEach(imperatClasses::add);
                references.classes.stream().filter(name -> isServerClass(name) && !api.hasClass(name))
                        .forEach(name -> missing.add(name + " in " + imperatClass));
                references.members.stream().filter(member -> isServerClass(member.owner) && !api.hasMember(member.owner, member.signature))
                        .forEach(member -> missing.add(member.owner + "#" + member.signature + " in " + imperatClass));
            }

            assertTrue(visited.contains("studio/mevera/imperat/backend/modern/argument/PaperArgumentMappings"), "the walk stopped early");
            assertEquals("", String.join("\n", missing));
        }
    }

    private static boolean isServerClass(String name) {
        return SERVER_PACKAGES.stream().anyMatch(name::startsWith);
    }

    /** @param signature the name and the descriptor */
    private record Member(String owner, String signature) {
    }

    /** Every class, method and field that occurs in a class file, also in lambdas and method references. */
    private static final class References extends Remapper {

        private final Set<String> classes = new HashSet<>();
        private final Set<Member> members = new HashSet<>();

        static References of(String className) throws IOException {
            var references = new References();
            try (InputStream classFile = ModernBackendLinkageTest.class.getClassLoader().getResourceAsStream(className + ".class")) {
                new ClassReader(classFile).accept(new ClassRemapper(new ClassWriter(0), references), 0);
            }
            return references;
        }

        @Override
        public String map(String className) {
            classes.add(className);
            return className;
        }

        @Override
        public String mapMethodName(String owner, String name, String descriptor) {
            members.add(new Member(owner, name + descriptor));
            return name;
        }

        @Override
        public String mapFieldName(String owner, String name, String descriptor) {
            members.add(new Member(owner, name + descriptor));
            return name;
        }
    }

    /** The class files of a Paper API and of the libraries it brings along. None of them is loaded. */
    private static final class PaperApi implements AutoCloseable {

        /** The supertypes and the members a class declares itself. */
        private record Declaration(List<String> supertypes, Set<String> members) {
        }

        private final URLClassLoader classFiles;
        private final Map<String, Declaration> declarations = new HashMap<>();

        PaperApi(String classPath) {
            this.classFiles = new URLClassLoader(
                    Arrays.stream(classPath.split(File.pathSeparator)).map(PaperApi::toUrl).toArray(URL[]::new),
                    ClassLoader.getPlatformClassLoader()
            );
        }

        private static URL toUrl(String path) {
            try {
                return new File(path).toURI().toURL();
            } catch (MalformedURLException e) {
                throw new IllegalArgumentException(path, e);
            }
        }

        boolean hasClass(String name) {
            return classFiles.getResource(name + ".class") != null;
        }

        /** Also looks at inherited members, like the JVM. */
        boolean hasMember(String owner, String signature) {
            if (!hasClass(owner)) {
                return false;
            }
            Declaration declaration = declarations.computeIfAbsent(owner, this::read);
            return declaration.members.contains(signature)
                           || declaration.supertypes.stream().anyMatch(supertype -> hasMember(supertype, signature));
        }

        private Declaration read(String name) {
            List<String> supertypes = new ArrayList<>();
            Set<String> members = new HashSet<>();
            try (InputStream classFile = classFiles.getResourceAsStream(name + ".class")) {
                new ClassReader(classFile).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                        supertypes.addAll(List.of(interfaces));
                        if (superName != null) {
                            supertypes.add(superName);
                        }
                    }

                    @Override
                    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                        members.add(name + descriptor);
                        return null;
                    }

                    @Override
                    public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                        members.add(name + descriptor);
                        return null;
                    }
                }, ClassReader.SKIP_CODE);
            } catch (IOException e) {
                throw new IllegalStateException(name, e);
            }
            return new Declaration(supertypes, members);
        }

        @Override
        public void close() throws IOException {
            classFiles.close();
        }
    }
}
