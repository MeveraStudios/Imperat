#!/usr/bin/env bash
#
# Starts the Paper server in a directory with the ImperatSmoke plugins and fails unless the self test passes.
# The directory has to contain paper.jar, plugins/ImperatSmoke.jar and plugins/ImperatSmokeBootstrap.jar. Everything the
# server prints ends up in console.log.
#
# Usage: run-self-test.sh <server directory> [time limit in seconds]

set -uo pipefail

cd "$1" || exit 1
time_limit=${2:-300}
log=console.log

# A small world that nobody can join.
cat > server.properties <<'PROPERTIES'
server-ip=127.0.0.1
level-type=minecraft\:flat
generate-structures=false
view-distance=2
simulation-distance=2
PROPERTIES

# Functions with a command of ImperatSmokeBootstrap. Minecraft reads them before there are plugins, and drops one if it
# does not know its command. Up to 1.20.6 the directory is called "functions".
pack=world/datapacks/imperatsmoke
mkdir -p "$pack"/data/imperatsmoke/{function,functions}
echo '{"pack": {"pack_format": 61, "description": "Uses a command from a bootstrapper"}}' > "$pack/pack.mcmeta"
echo 'smokeboot ping' | tee "$pack"/data/imperatsmoke/{function,functions}/boot.mcfunction > /dev/null
echo 'smokeboot guarded' | tee "$pack"/data/imperatsmoke/{function,functions}/guarded.mcfunction > /dev/null

timeout --kill-after=30 "$time_limit" \
  java -Xms1G -Xmx2G \
  -Dcom.mojang.eula.agree=true \
  -Dimperat.smoke.exit=true \
  -Dimperat.smoke.bootstrap=true \
  -Dterminal.ansi=false \
  -jar paper.jar --nogui < /dev/null 2>&1 | tee "$log"
status=${PIPESTATUS[0]}

problems=()

if [ "$status" -eq 124 ] || [ "$status" -eq 137 ]; then
  problems+=("The server was still running after $time_limit seconds.")
elif [ "$status" -ne 0 ]; then
  problems+=("The server exited with status $status.")
fi

while IFS= read -r line; do
  problems+=("$line")
done < <(grep -oE '\[IMPERAT-SMOKE\] FAIL .*' "$log")

result=$(grep -oE '\[IMPERAT-SMOKE\] RESULT passed=[1-9][0-9]* failed=[0-9]+' "$log")
case "$result" in
  "") problems+=("The self test did not print a result.") ;;
  *" failed=0") ;;
  *) problems+=("$result") ;;
esac

# Paper goes on without the plugin, or without its commands, after these.
while IFS= read -r line; do
  problems+=("$line")
done < <(grep -E "Could not (load|run|pass event).*ImperatSmoke|Error (occurred while (enabling|disabling)|initializing plugin).*ImperatSmoke" "$log")

# A stack trace through the plugin before the first check. Later ones belong to a check, which reports them itself.
# Paper puts its log prefix in front of a trace that was printed with printStackTrace().
# Not a pipe into 'grep -q': grep stops at the first match, which breaks sed, and with pipefail that reads as no match.
startup_frame=$(sed -nE '/\[IMPERAT-SMOKE\]/q; /^(\[[^]]*\]:)?\s+at .*studio\.mevera\.imperat/{p;q}' "$log")
if [ -n "$startup_frame" ]; then
  problems+=("The plugin caused an exception while the server started:" "$startup_frame")
fi

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
  {
    echo '```'
    grep -oE '\[IMPERAT-SMOKE\] .*' "$log" | sed 's/^\[IMPERAT-SMOKE\] //'
    echo '```'
  } >> "$GITHUB_STEP_SUMMARY"
fi

if [ "${#problems[@]}" -gt 0 ]; then
  echo
  echo "The self test failed:"
  printf '  %s\n' "${problems[@]}"
  exit 1
fi
echo
echo "The self test passed."
