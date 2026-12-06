# Map Queue

A [Prism](https://github.com/MonsterMilo/prism) plugin: `/req <map>` queues a Bed Wars map for you
from the lobby, the way you'd do it by hand.

1. Not in a Bed Wars lobby: `/l bedwars`. In one but the NPC isn't near: `/stuck`.
2. The mode's NPC too far away: holds your Teleport Stick and aims it just in front of the NPC.
3. Clicks the NPC, then Map Selector, then the map (going through the pages). A map on no page isn't
   in rotation.

Hypixel's menus stay off your screen, and a plain screen covers the game while it works. It only runs
when you type it, and only from a lobby.

## Install

1. Prism 0.51.0 or newer.
2. Download `map-queue.jar` from the [latest release](https://github.com/MonsterMilo/map-queue/releases/latest)
   and put it in Prism's plugins folder (or add it from the Prism app).
3. Turn it on in Prism's menu (plugins you add by hand start off).
4. Equip the Teleport Stick in Hypixel's lobby (Collectibles > Gadgets).

## Use

| Command | What it does |
|---|---|
| `/req <map>` | Queues that map in your last Bed Wars mode (Doubles at first) |
| `/req <mode> <map>` | Queues it in a mode: `solo`, `doubles`, `3s`, `4s`, `4v4` |
| `/req random` | Picks Random Map |
| `/req stop` | Stops |
| `/req last` | How long each step of the last /req took |

Part of a name is enough (`/req light` finds Lighthouse). It stops on Esc, `/req stop`, a command
that moves you (`/l`, `/play`...), a Hypixel error or slow-down, or after 30 seconds.

## Settings

- Cover the screen (on): hides the game behind a plain screen while /req works

## Build

```
gradle build          # build/libs/map-queue.jar, and the self test
tests/fake-game.sh /path/to/prism   # runs it in Prism's stand-in game (Linux)
```

`libs/prism-api.jar` comes from the Prism release named in `gradle.properties`.
