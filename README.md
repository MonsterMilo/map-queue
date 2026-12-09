# Map Queue

A [Prism](https://github.com/MonsterMilo/prism) plugin: `/req <map>` queues a Bed Wars map for you
from the lobby, the way you'd do it by hand.

1. Not in a Bed Wars lobby: `/l bedwars`. In one but the NPC isn't near: `/stuck`.
2. The mode's NPC out of reach (3 blocks, as for a click by hand): holds your Teleport Stick and aims it
   just in front of the NPC.
3. Clicks the NPC, then Map Selector, then the map (going through the pages). A map on no page isn't
   in rotation.

Hypixel's menus stay off your screen, and a plain screen covers the game while it works. It only runs
when you type it, from anywhere on Hypixel (a game or its pregame lobby too: it goes to the Bed Wars
lobby first).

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
| `/req random` | Picks Random Map (never Random Favorite) |
| `/req list` (or `/req <mode> list`) | Queues a random map from your map list; one that isn't in rotation is skipped for the next. `/req list not <map>` leaves that map out unless it's the only one (Prism's Auto Dodge skips the map you dodged) |
| `/req stop` (or `cancel`) | Stops |
| `/req last` (or `times`) | When each step of the last /req happened |

The start of a name, or of a word in it, is enough (`/req light` finds Lighthouse, `/req tower` finds
Light Tower). Your last Bed Wars mode is the one you last played or asked for. It stops on Esc,
`/req stop`, a command that moves you (`/l`, `/play`...), a Hypixel error or slow-down, or after 30
seconds. After a slow-down it waits 10 seconds before the next /req.

## Settings

- Cover the screen (on): hides the game behind a plain screen while /req works
- Map list: maps for `/req list`, comma separated. Prism's Auto requeue and Auto Dodge can queue from it too

## Build

```
mkdir -p libs
curl -fsSL -o libs/prism-api.jar https://github.com/MonsterMilo/prism/releases/download/v0.51.0/prism-api.jar
gradle build          # build/libs/map-queue.jar, and the self test
tests/fake-game.sh /path/to/prism   # runs it in Prism's stand-in game (Linux)
```

`libs/prism-api.jar` comes from the Prism release named in `gradle.properties`.
