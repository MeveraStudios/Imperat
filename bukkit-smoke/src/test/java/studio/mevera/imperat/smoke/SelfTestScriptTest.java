package studio.mevera.imperat.smoke;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Runs {@code ci/run-self-test.sh} with a {@code java} that only prints a server log. The script needs the GNU tools. */
@EnabledOnOs(OS.LINUX)
class SelfTestScriptTest {

    private static final String STARTUP = """
            [12:00:00 INFO]: [PluginInitializerManager] Initialized 1 plugin
            [12:00:01 INFO]: [ImperatSmoke] Enabling ImperatSmoke v4.5.0
            """;
    private static final String CHECKS = """
            [12:00:02 INFO]: [IMPERAT-SMOKE] BACKEND MODERN_NATIVE_BRIGADIER on Minecraft 1.21.4
            [12:00:02 INFO]: [IMPERAT-SMOKE] PASS backend
            """;
    private static final String RESULT = """
            [12:00:03 INFO]: [IMPERAT-SMOKE] RESULT passed=1 failed=0
            [12:00:03 INFO]: Stopping server
            """;

    @TempDir
    Path directory;
    private Path server;
    private Path tools;

    @BeforeEach
    void setUp() throws IOException {
        server = Files.createDirectory(directory.resolve("server"));
        tools = Files.createDirectory(directory.resolve("tools"));
    }

    @Test
    void passesWhenEveryCheckPassed() throws Exception {
        assertPasses(runServer(STARTUP + CHECKS + RESULT));
    }

    @Test
    void failsOnAFailedCheck() throws Exception {
        String failure = "[IMPERAT-SMOKE] FAIL greedy/dispatch: rejected";

        assertFails(failure, runServer(STARTUP + CHECKS + "[12:00:02 INFO]: " + failure + "\n" + RESULT));
    }

    @Test
    void failsWithoutAResult() throws Exception {
        assertFails("The self test did not print a result.", runServer(STARTUP + CHECKS));
    }

    @Test
    void failsWhenTheResultCountsAFailure() throws Exception {
        String result = "[IMPERAT-SMOKE] RESULT passed=1 failed=1";

        assertFails(result, runServer(STARTUP + CHECKS + "[12:00:03 INFO]: " + result + "\n"));
    }

    @Test
    void failsWhenThePluginCannotBeEnabled() throws Exception {
        String error = "[12:00:01 ERROR]: Error occurred while enabling ImperatSmoke v4.5.0 (Is it up to date?)";

        assertFails(error, runServer(STARTUP + error + "\n" + CHECKS + RESULT));
    }

    /** The long trace does not fit into a pipe, so a command that reads only its beginning breaks the one that writes it. */
    @ParameterizedTest
    @ValueSource(ints = {1, 1_000, 20_000})
    void failsOnAnExceptionOfThePluginDuringTheStart(int frames) throws Exception {
        assertFails("The plugin caused an exception while the server started",
                runServer(STARTUP + stackTrace("ImperatSmoke.jar//studio.mevera.imperat.BukkitImperat", frames) + CHECKS + RESULT));
    }

    @Test
    void failsOnAnExceptionThatThePluginPrintsDuringTheStart() throws Exception {
        String trace = stackTrace("ImperatSmoke.jar//studio.mevera.imperat.BukkitImperat", 20);

        assertFails("The plugin caused an exception while the server started",
                runServer(STARTUP + trace.replace("\tat ", "[12:00:01 WARN]: \tat ") + CHECKS + RESULT));
    }

    @Test
    void ignoresAnExceptionOfAnotherPluginDuringTheStart() throws Exception {
        assertPasses(runServer(STARTUP + stackTrace("Other.jar//com.example.Other", 20) + CHECKS + RESULT));
    }

    /** A check that expects an exception, or knows about it, reports that itself. */
    @Test
    void ignoresAnExceptionDuringTheChecks() throws Exception {
        assertPasses(runServer(STARTUP + CHECKS + stackTrace("ImperatSmoke.jar//studio.mevera.imperat.BukkitImperat", 20) + RESULT));
    }

    @Test
    void failsWhenTheBootstrapperFails() throws Exception {
        assertFails("The plugin caused an exception while the server started",
                runServer(stackTrace("ImperatSmokeBootstrap.jar//studio.mevera.imperat.ImperatBootstrap", 20) + STARTUP + CHECKS + RESULT));
    }

    @Test
    void failsWhenTheServerCrashes() throws Exception {
        assertFails("The server exited with status 3.", runServer(STARTUP + CHECKS + RESULT, "exit 3", 60));
    }

    @Test
    void failsWhenTheServerDoesNotStop() throws Exception {
        assertFails("The server was still running after 1 seconds.", runServer(STARTUP + CHECKS + RESULT, "exec sleep 60", 1));
    }

    /** The server loads the data packs before the self test can do anything. */
    @Test
    void addsTheFunctionsThatTheSelfTestRuns() throws Exception {
        String afterwards = "find world/datapacks -type f | sort > files.txt\nexit 0";

        assertPasses(runServer(STARTUP + CHECKS + RESULT, afterwards, 60));

        Path pack = Path.of("world", "datapacks", "imperatsmoke");
        assertEquals(List.of(
                pack.resolve("data/imperatsmoke/function/boot.mcfunction").toString(),
                pack.resolve("data/imperatsmoke/function/guarded.mcfunction").toString(),
                pack.resolve("data/imperatsmoke/functions/boot.mcfunction").toString(),
                pack.resolve("data/imperatsmoke/functions/guarded.mcfunction").toString(),
                pack.resolve("pack.mcmeta").toString()), Files.readAllLines(server.resolve("files.txt")));
        assertEquals("smokeboot ping\n", Files.readString(server.resolve(pack).resolve("data/imperatsmoke/function/boot.mcfunction")));
        assertEquals("smokeboot guarded\n", Files.readString(server.resolve(pack).resolve("data/imperatsmoke/function/guarded.mcfunction")));
    }

    private static String stackTrace(String type, int frames) {
        return "[12:00:01 WARN]: java.lang.IllegalStateException: broken\n" + ("\tat " + type + ".run(Source.java:1)\n").repeat(frames);
    }

    private ScriptResult runServer(String log) throws Exception {
        return runServer(log, "exit 0", 60);
    }

    private ScriptResult runServer(String log, String afterwards, int timeLimit) throws Exception {
        Files.writeString(server.resolve("server-output.txt"), log);
        Path java = Files.writeString(tools.resolve("java"), "#!/bin/sh\ncat server-output.txt\n" + afterwards + "\n");
        assertTrue(java.toFile().setExecutable(true));

        Path output = directory.resolve("script-output.txt");
        ProcessBuilder script = new ProcessBuilder("bash", "ci/run-self-test.sh", server.toString(), String.valueOf(timeLimit))
                                        .redirectErrorStream(true)
                                        .redirectOutput(output.toFile());
        Map<String, String> environment = script.environment();
        environment.merge("PATH", tools.toString(), (path, first) -> first + File.pathSeparator + path);
        // Otherwise these runs show up in the summary of the workflow that runs this test.
        environment.remove("GITHUB_STEP_SUMMARY");
        int status = script.start().waitFor();
        return new ScriptResult(status, Files.readString(output));
    }

    private static void assertPasses(ScriptResult result) {
        assertEquals(0, result.status(), result::verdict);
    }

    private static void assertFails(String problem, ScriptResult result) {
        assertEquals(1, result.status(), result::verdict);
        assertTrue(result.verdict().contains(problem), result::verdict);
    }

    private record ScriptResult(int status, String output) {

        /** What the script says after the log of the server. */
        String verdict() {
            return output.substring(Math.max(0, output.lastIndexOf("\nThe self test ")));
        }
    }
}
