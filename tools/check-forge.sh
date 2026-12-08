#!/usr/bin/env bash
# mtg-table — assert the Forge jar is present and carries every class we link.
# Copyright (C) 2026 mtg-table contributors.
# SPDX-License-Identifier: GPL-3.0-or-later
#
# This is the gate for build.sh and run.sh.  It prints the jar's sha256 (which
# goes into the frame log's session header, so a bug report names the exact
# engine build) and exits non-zero if anything is missing.
#
# D556, the pin (report 14 §5.2): when config.json's forgeJar names the pinned
# engine -- tools/forge-engine.json's var/forge-engine/<version>/<jarName> -- and
# $FORGE_JAR does not override it, the jar must ALSO be the pin's bytes (sha256)
# and its manifest the pin's Implementation-Version; a failure names
# tools/get-forge.sh.  A forgeJar under var/forge-engine/ that is not the pin's
# path fails too.  An explicit FORGE_JAR= that names another file is allowed
# (that is how tools/audit-deck.mjs measures the next release) and prints a loud
# UNPINNED ENGINE line instead.  While config.json names ~/forge/... (2.0.14
# until the switch commit) none of this applies and nothing changes.
#
# Usage:  ./tools/check-forge.sh            # jar from config.json
#         FORGE_JAR=/path/to.jar ./tools/check-forge.sh
set -euo pipefail

. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/config.sh"

PINNED=0
if forge_jar_overridden; then
  echo "UNPINNED ENGINE: FORGE_JAR=$FORGE_JAR overrides config.json's forgeJar ($(forge_jar_configured)); the pin in tools/forge-engine.json is not checked"
elif forge_jar_is_pinned; then
  PINNED=1
else
  case "$(realpath -m -- "$FORGE_JAR")/" in
    "$(realpath -m -- "$REPO_ROOT/var/forge-engine")"/*)
      echo "config.json's forgeJar names $FORGE_JAR, under var/forge-engine/ but not the engine tools/forge-engine.json pins ($(forge_pinned_jar)); fix config.json or the pin"
      exit 1 ;;
  esac
fi

[ -f "$FORGE_JAR" ] || {
  echo "FORGE_JAR not found: $FORGE_JAR"
  [ "$PINNED" = 1 ] && echo "  it is the pinned engine: run ./tools/get-forge.sh"
  exit 1
}

# This machine has a JRE only: javap lives in the jdk.jdeps module, not on PATH.
javap() { java -m jdk.jdeps/com.sun.tools.javap.Main "$@"; }

# The eight classes the whole design stands on.  If the jar is swapped for a
# different Forge build and one of these is gone, we want to know here and not
# three hundred lines into a stack trace.
for c in forge.gui.interfaces.IGuiGame \
         forge.gui.interfaces.IGuiBase \
         forge.gamemodes.match.AbstractGuiGame \
         forge.gamemodes.match.HostedMatch \
         forge.gui.control.GameEventForwarder \
         forge.util.MyRandom \
         org.eclipse.jetty.util.ajax.JSON \
         io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler; do
  javap -cp "$FORGE_JAR" "$c" >/dev/null 2>&1 \
    || { echo "MISSING CLASS: $c"; exit 1; }
done

# The members Snap and Bootstrap reach for that a different Forge build could
# plausibly not have.  A class-level check is not enough for these: each one is
# a specific accessor or enum constant, and the failure mode of a missing one is
# a compile error three hundred lines away from the reason.
#   CardView.canFaceDownBeShownTo  the identity gate (protocol 3.2 `alt`)
#   CardView.getAlternateState     the one place a face-down card's face is read
#   CardView.isToken               protocol 3.2 `token`
#   PlayerView.getLibrary          protocol 3.4 `library.cards`
#   FPref.UI_SELECT_FROM_CARD_DISPLAYS / LOAD_CARD_SCRIPTS_LAZILY  decisions D13/D14
check_member() {
  local class="$1" needle="$2"
  javap -cp "$FORGE_JAR" "$class" 2>/dev/null | grep -q -- "$needle" \
    || { echo "MISSING MEMBER: $class :: $needle"; exit 1; }
}
check_member forge.game.card.CardView 'canFaceDownBeShownTo(forge.game.player.PlayerView)'
check_member forge.game.card.CardView 'getAlternateState()'
check_member forge.game.card.CardView 'isToken()'
check_member forge.game.player.PlayerView 'getLibrary()'
check_member 'forge.localinstance.properties.ForgePreferences$FPref' 'UI_SELECT_FROM_CARD_DISPLAYS'
check_member 'forge.localinstance.properties.ForgePreferences$FPref' 'LOAD_CARD_SCRIPTS_LAZILY'
# D553: Bootstrap turns both off in memory (2.0.14's mana undo and no replay files).
check_member 'forge.localinstance.properties.ForgePreferences$FPref' 'UI_UNDO_MODE'
check_member 'forge.localinstance.properties.ForgePreferences$FPref' 'UI_RECORD_REPLAYS'
check_member 'forge.localinstance.properties.ForgePreferences$FPref' 'YIELD_DECLINE_SCOPE_STACK_YIELD'
check_member 'forge.localinstance.properties.ForgePreferences$FPref' 'YIELD_DECLINE_SCOPE_NO_ACTIONS'
check_member forge.game.zone.MagicStack 'public final boolean undo()'
check_member forge.localinstance.properties.AbstractPreferences 'setPref(T, java.lang.String)'
# The four event kinds added by amendment P4 (report 06 section 5.3).
for c in forge.game.event.GameEventScry \
         forge.game.event.GameEventSurveil \
         forge.game.event.GameEventCardPhased \
         forge.game.event.GameEventCardForetold; do
  javap -cp "$FORGE_JAR" "$c" >/dev/null 2>&1 \
    || { echo "MISSING CLASS: $c"; exit 1; }
done

echo "forge jar: $FORGE_JAR"
sha256sum "$FORGE_JAR"

# D556: the pin, after the class and member checks (report 14 §5.2).
if [ "$PINNED" = 1 ]; then
  want_sha="$(forge_pin_get jarSha256)"
  want_impl="$(forge_pin_get implementationVersion)"
  got_sha="$(sha256sum "$FORGE_JAR" | cut -d' ' -f1)"
  [ "$got_sha" = "$want_sha" ] || {
    echo "jar is not the pinned engine: its sha256 is $got_sha, tools/forge-engine.json pins $want_sha; run ./tools/get-forge.sh"
    exit 1
  }
  if command -v unzip >/dev/null 2>&1; then
    mf="$(unzip -p "$FORGE_JAR" META-INF/MANIFEST.MF)"
  else
    mf="$(python3 -I -c 'import sys,zipfile;sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read("META-INF/MANIFEST.MF"))' "$FORGE_JAR")"
  fi
  got_impl="$(printf '%s\n' "$mf" | tr -d '\r' | awk '
    /^ / { if (k == "Implementation-Version") v = v substr($0, 2); next }
    { k = $0; sub(/:.*/, "", k); if (k == "Implementation-Version") { v = $0; sub(/^[^:]*: ?/, "", v) } }
    END { print v }')"
  [ "$got_impl" = "$want_impl" ] || {
    echo "jar is not the pinned engine: its manifest says Implementation-Version $got_impl, tools/forge-engine.json pins $want_impl; run ./tools/get-forge.sh"
    exit 1
  }
  echo "pinned engine: $(forge_pin_get version) ($want_impl), sha256 matches tools/forge-engine.json"
fi
echo "forge jar OK"
