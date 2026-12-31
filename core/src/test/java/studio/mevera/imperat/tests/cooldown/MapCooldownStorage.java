package studio.mevera.imperat.tests.cooldown;

import studio.mevera.imperat.command.cooldown.CooldownKey;
import studio.mevera.imperat.command.cooldown.CooldownStorage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/** Stands in for a database: outlives an Imperat instance and may be used by several. */
class MapCooldownStorage implements CooldownStorage {

    final Map<CooldownKey, Instant> ends = new ConcurrentHashMap<>();
    /** The method and the thread of every call. */
    final List<String> calls = Collections.synchronizedList(new ArrayList<>());
    final List<Thread> threads = Collections.synchronizedList(new ArrayList<>());

    @Override
    public Optional<Instant> tryAcquire(CooldownKey key, Instant now, Duration duration) {
        called("tryAcquire");
        AtomicReference<Instant> running = new AtomicReference<>();
        ends.compute(key, (ignored, end) -> {
            if (end != null && now.isBefore(end)) {
                running.set(end);
                return end;
            }
            return now.plus(duration);
        });
        return Optional.ofNullable(running.get());
    }

    @Override
    public void start(CooldownKey key, Instant now, Duration duration) {
        called("start");
        ends.put(key, now.plus(duration));
    }

    @Override
    public Optional<Instant> getEnd(CooldownKey key) {
        called("getEnd");
        return Optional.ofNullable(ends.get(key));
    }

    @Override
    public void remove(CooldownKey key) {
        called("remove");
        ends.remove(key);
    }

    /** The pathways that have a cooldown, whoever ran them. */
    List<String> pathways() {
        return ends.keySet().stream().map(CooldownKey::pathway).sorted().toList();
    }

    void called(String method) {
        calls.add(method);
        threads.add(Thread.currentThread());
    }
}
