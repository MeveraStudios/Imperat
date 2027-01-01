# Benchmarks

[JMH](https://github.com/openjdk/jmh) benchmarks for the core: executing commands, completing them and registering
them. The module is not published. Every build compiles it, but only the `jmh` task runs it.

| Benchmark                                             | What one operation is                                              |
|-------------------------------------------------------|--------------------------------------------------------------------|
| `ExecutionBenchmark.subcommandWithTwoArguments`       | Execute `economy give steve 64`                                    |
| `ExecutionBenchmark.subcommandWithSwitchAndValueFlag` | Execute `economy ban steve -silent -reason griefing`               |
| `ExecutionBenchmark.lastOf100Subcommands`             | Execute the last of 100 sibling subcommands                        |
| `ExecutionBenchmark.overloadedCommand`                | Execute one of three overloads of `teleport`                       |
| `CompletionBenchmark.autoComplete`                    | Complete with `imperat.autoComplete`, which uses another thread    |
| `CompletionBenchmark.autoCompleteOnCallingThread`     | The same with `suggestionExecutor(Runnable::run)`                  |
| `CompletionBenchmark.tabCompleteOnCallingThread`      | Complete with `command.tree().tabComplete`, without another thread |
| `RegistrationBenchmark.classWith100Subcommands`       | Register an annotated class with 100 subcommands in a new Imperat  |

The completion benchmarks run once for each `target`:

- `SUBCOMMAND_OF_2` and `SUBCOMMAND_OF_100`: a subcommand name among 2 or 100 subcommands.
- `ARGUMENT_OF_1000`: an argument whose provider returns 1000 suggestions, of which the typed text keeps 10.
- `FLAGS`: the names of a switch and a value flag.

Before anything is measured, the setup checks that each command succeeds with the right values and that each completion
returns the expected entries. If a check fails, the run stops with an error.

## Run

Everything after `--args` goes to JMH. Run from the root of the repository:

```shell
# All of them, about 8 minutes
./gradlew :benchmarks:jmh

# One class, one benchmark, or one completion target (the name is a regular expression)
./gradlew :benchmarks:jmh --args="ExecutionBenchmark"
./gradlew :benchmarks:jmh --args="ExecutionBenchmark.overloadedCommand"
./gradlew :benchmarks:jmh --args="CompletionBenchmark -p target=FLAGS"

# A quick look: 1 fork, 3 warmup and 3 measured iterations
./gradlew :benchmarks:jmh --args="ExecutionBenchmark -f 1 -wi 3 -i 3"

# Also count the allocated bytes (gc.alloc.rate.norm)
./gradlew :benchmarks:jmh --args="ExecutionBenchmark -prof gc"

# Every JMH option
./gradlew :benchmarks:jmh --args="-h"
```

## Compare two branches

Run the same benchmarks on both branches, on the same idle machine and with the same JDK, and save each result. The
path is relative to this module, and `build/` is ignored by git, so the first file is still there after the switch:

```shell
git switch master
./gradlew :benchmarks:jmh --args="ExecutionBenchmark -rf text -rff build/before.txt"

git switch my-branch
./gradlew :benchmarks:jmh --args="ExecutionBenchmark -rf text -rff build/after.txt"

diff benchmarks/build/before.txt benchmarks/build/after.txt
```

Both branches need this module. If the difference is small, run both a second time: a real difference comes back.

## Read the result

```
Benchmark                              Mode  Cnt  Score   Error  Units
ExecutionBenchmark.overloadedCommand   avgt   15  1000 ±   50    ns/op
```

These numbers are made up. The line says that one execution takes 1000 ns on average, and that JMH is 99.9% confident
that the average is between 950 and 1050 ns.

- The score is time per operation, so lower is better. Execution and completion are in nanoseconds, registration is in
  microseconds.
- If the ranges of two results overlap, the run does not show a difference.
- If the error is a large part of the score, the machine was busy or the run was too short. Do not use that result.
- Compare only results from one machine. The scores of two machines say nothing about the code.
- The allocated bytes from `-prof gc` hardly depend on how busy the machine is, so they show small changes better than
  the time does.
- `autoComplete` minus `autoCompleteOnCallingThread` is roughly the cost of using another thread.
- The scores are for warmed up code. A server registers its commands once, right after it starts, so a real registration
  takes longer than `classWith100Subcommands` says.
