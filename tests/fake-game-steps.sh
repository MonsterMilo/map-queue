# ---- Map Queue in the fake game
L="$W/home/logs/prism.log"; O="$W/out.txt"
wait_for "$L" "enabled Map Queue"
lines() { grep -c "$1" "$O" || true; }
# /req from the main lobby: /l bedwars, the Teleport Stick to the Doubles NPC, its menu, the map selector, page 2, the map
flag hypixel 1
flag location "lobby1 MAIN mainlobby1 LOBBY -"
wait_for "$L" "location .*lobby1"
say "/req lighthouse"
wait_for "$O" "SERVER GOT C01PacketChatMessage /l bedwars"
wait_for "$O" "GAME joined the bed wars lobby"
wait_for "$O" "GAME USE §aTeleport Stick"
wait_for "$O" "GAME teleported to"
wait_for "$O" "GAME INTERACT_AT"
for _ in $(seq 1 100); do grep -q "GAME sent to Lighthouse" "$O" && break; sleep 0.1; done
grep -q "GAME sent to Lighthouse" "$O" || fail "/req lighthouse didn't get to the game: $(grep -E 'GAME (npc|teleported|INTERACT)|/req|SERVER GOT C0' "$O" | tail -15)"
grep -q "GAME npc too far" "$O" && fail "the stick didn't get close enough"
grep -q "SERVER GOT C0EPacketClickWindow 8 35 0 0 §aNext Page" "$O" || fail "didn't go to the next page"
grep -E "GAME RECV .* (S2DPacketOpenWindow|S30PacketWindowItems|S2EPacketCloseWindow)" "$O" && fail "a lobby menu reached the game"
grep -q "GAME SCREEN .*GuiChest" "$O" && fail "a lobby menu showed"
grep -q "Couldn.t queue" "$O" && fail "/req said something went wrong: $(grep "Couldn.t queue" "$O")"
say "/req last"
T="[0-9.]*s"
wait_for "$O" "Last /req §8» §7in lobby $T, NPC found $T, aimed stick $T, teleported $T, aimed at NPC $T, NPC menu open $T, clicked selector $T, map page 1 $T, map page 2 $T, clicked map $T, joined $T (menu from right-click)"
echo "ok  /req lighthouse: /l bedwars, Teleport Stick, NPC, map selector, next page, joined, menus off the screen"

# in a game: refused
wait_for "$L" "location .*mini9"
say "/req glacier"
wait_for "$O" "/req works from a lobby"
# random, already next to the NPC (no stick, no /l)
flag location "lobby7 BEDWARS bedwarslobby7 LOBBY -"
sleep 1
USES=$(lines "GAME USE")
say "/req 2s random"
for _ in $(seq 1 100); do grep -q "GAME sent to Random Map" "$O" && break; sleep 0.1; done
grep -q "GAME sent to Random Map" "$O" || fail "/req random: $(grep 'GAME sent\|queue' "$O" | tail -3)"
[ "$(lines "GAME USE")" = "$USES" ] || fail "used the stick next to the NPC"
echo "ok  /req random next to the NPC; refused in a game"

# a map on no page: not in rotation, the menu closed
flag location "lobby7 BEDWARS bedwarslobby7 LOBBY -"
sleep 0.5
say "/req doubles nowhere"
wait_for "$O" "§dnowhere§7 isn't in rotation for §fDoubles"
wait_for "$O" "SERVER GOT C0DPacketCloseWindow 8"
echo "ok  not in rotation, menu closed"

# stops: Hypixel's slow down, /req stop, a command you type
flag hypixel 0
flag location "lobby1 MAIN mainlobby1 LOBBY -"
sleep 0.5
N=$(lines "SERVER GOT C01PacketChatMessage /l bedwars")
say "/req aquarium"
for _ in $(seq 1 50); do [ "$(lines "SERVER GOT C01PacketChatMessage /l bedwars")" -gt "$N" ] && break; sleep 0.1; done
flag system "Woah there, slow down!"
wait_for "$O" "Couldn.t queue §daquarium§c: Hypixel asked to slow down"
say "/req aquarium"
wait_for "$O" "Hypixel asked to slow down: try again in"
say "/req"
wait_for "$O" "Usage: §e/req <map>"
sleep 10.5
say "/req aquarium"
sleep 0.3
say "/req glacier"
wait_for "$O" "Already queuing aquarium"
say "/req stop"
wait_for "$O" "Stopped queuing §daquarium§7."
say "/req aquarium"
sleep 0.5
say "/l"
wait_for "$O" "Stopped queuing §daquarium§7 (you typed /l)."
echo "ok  stops on Hypixel's slow down (and waits before the next), /req stop and a moving command; one at a time"
# not a lobby Hypixel named (a server with no lobby): nothing is sent
flag location "-"
sleep 0.5
N=$(lines "SERVER GOT C01PacketChatMessage"); R=$(lines "/req works from a lobby")
say "/req aquarium"
for _ in $(seq 1 50); do [ "$(lines "/req works from a lobby")" -gt "$R" ] && break; sleep 0.1; done
[ "$(lines "/req works from a lobby")" -gt "$R" ] || fail "not refused outside a lobby"
sleep 0.5
[ "$(lines "SERVER GOT C01PacketChatMessage")" = "$N" ] || fail "sent something without knowing it's in a lobby"
echo "ok  refused (nothing sent) where Hypixel names no lobby"
echo "ALL PASSED"
