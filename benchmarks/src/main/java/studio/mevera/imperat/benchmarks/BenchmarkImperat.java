package studio.mevera.imperat.benchmarks;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BaseImperat;
import studio.mevera.imperat.ConfigBuilder;
import studio.mevera.imperat.ImperatConfig;

/**
 * Imperat without a platform and with its default configuration, so that the benchmarks measure the core alone.
 */
final class BenchmarkImperat extends BaseImperat<BenchmarkSource> {

    private BenchmarkImperat(ImperatConfig<BenchmarkSource> config) {
        super(config);
    }

    static BenchmarkImperat create() {
        return new Builder().build();
    }

    /** Computes suggestions on the thread that asks for them. */
    static BenchmarkImperat createCompletingOnCallingThread() {
        return new Builder().suggestionExecutor(Runnable::run).build();
    }

    @Override
    public BenchmarkSource createDummySender() {
        return new BenchmarkSource();
    }

    @Override
    public BenchmarkSource wrapSender(Object sender) {
        return (BenchmarkSource) sender;
    }

    @Override
    public Object getPlatform() {
        return this;
    }

    @Override
    public void shutdownPlatform() {
    }

    private static final class Builder extends ConfigBuilder<BenchmarkSource, BenchmarkImperat, Builder> {

        private Builder() {
            super(BenchmarkSource.class);
        }

        @Override
        public @NotNull BenchmarkImperat build() {
            return new BenchmarkImperat(config);
        }
    }
}
