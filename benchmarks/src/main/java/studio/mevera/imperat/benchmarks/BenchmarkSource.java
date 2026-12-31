package studio.mevera.imperat.benchmarks;

import studio.mevera.imperat.context.CommandSource;

/**
 * A command source that discards every message, so that no benchmark measures output.
 */
public final class BenchmarkSource implements CommandSource {

    @Override
    public String name() {
        return "benchmark";
    }

    @Override
    public Object origin() {
        return this;
    }

    @Override
    public void reply(String message) {
    }

    @Override
    public void warn(String message) {
    }

    @Override
    public void error(String message) {
    }

    @Override
    public boolean isConsole() {
        return true;
    }
}
