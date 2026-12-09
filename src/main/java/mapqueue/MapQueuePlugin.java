package mapqueue;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import prism.api.Draw;
import prism.api.Plugin;
import prism.api.PluginContext;
import prism.api.chat.Style;
import prism.api.command.Command;
import prism.api.command.CommandCall;
import prism.api.command.CommandException;
import prism.api.event.ChatReceiveEvent;
import prism.api.event.ChatSendEvent;
import prism.api.event.DisconnectEvent;
import prism.api.event.KeyEvent;
import prism.api.event.LocationEvent;
import prism.api.event.PacketReceiveEvent;
import prism.api.event.RenderOverlayEvent;
import prism.api.hypixel.Location;
import prism.api.settings.Setting;

/**
 * Map Queue: /req &lt;map&gt; queues a Bed Wars map from the lobby's NPC, the way you would by hand (see
 * {@link Run}). It only runs when you type it, only on Hypixel (from anywhere there: a game or its
 * pregame lobby too, with /l bedwars first), and covers the screen while it works. Event handlers run on the client thread except the packet one, which only counts server changes.
 */
public final class MapQueuePlugin implements Plugin, Run.Owner {
    private static final int ESC = 1;
    /** After Hypixel asks to slow down, /req waits this long before it sends anything again. */
    private static final long SLOW_DOWN_WAIT = 10000;

    private PluginContext ctx;
    private Setting<Boolean> cover;
    private Setting<String> maps;
    /** /req list: the list's other maps, tried in turn when one isn't in rotation. */
    private final java.util.ArrayDeque<String> listLeft = new java.util.ArrayDeque<>();
    private final AtomicInteger worlds = new AtomicInteger();

    private volatile Run run;
    /** The mode last played or asked for. */
    private volatile Lobby.Mode lastMode;
    private volatile String lastTimes;
    private volatile long slowUntil;
    /** The action bar line and until when it shows. */
    private volatile String status;
    private volatile long statusUntil;

    @Override
    public void onEnable(PluginContext ctx) {
        this.ctx = ctx;
        prism.api.settings.Section sec = ctx.settings().section("req", "Map Queue");
        cover = sec.toggle("cover", "Cover the screen", true).describe("Hides the game behind a plain screen while /req works");
        maps = sec.text("maps", "Map list", "").describe("Maps for /req list, comma separated: it queues one at random");
        ctx.commands().register(Command.builder("req")
                .description("Queues a Bed Wars map from the lobby")
                .usage("<map> | random | list [not <map>] | <mode> <map> | stop | last")
                .executes(this::command)
                .build());
        ctx.events().on(PacketReceiveEvent.class, e -> {
            if ("S07PacketRespawn".equals(e.name()) || "S01PacketJoinGame".equals(e.name())) worlds.incrementAndGet();
        });
        ctx.events().on(LocationEvent.class, e -> {
            Location l = e.location();
            Lobby.Mode m = l != null && l.is("BEDWARS") ? Lobby.Mode.byLocation(l.mode()) : null;
            if (m != null) lastMode = m;
        });
        ctx.events().on(ChatReceiveEvent.class, this::chat);
        ctx.events().on(ChatSendEvent.class, e -> {
            Run r = run;
            String typed = e.message() == null ? "" : e.message().trim();
            if (r != null && Lobby.MOVES.matcher(typed).find()) stop(r, "you typed " + typed.split(" ")[0]);
        });
        ctx.events().on(KeyEvent.class, e -> {
            Run r = run;
            if (r != null && e.pressed() && e.key() == ESC) {
                e.cancel();   // stops /req, without opening the pause menu
                stop(r, null);
            }
        });
        ctx.events().on(DisconnectEvent.class, e -> ctx.scheduler().runOnClientThread(() -> {
            Run r = run;
            if (r != null) {
                r.stopped = true;
                finish(r, false);
            }
        }));
        ctx.events().on(RenderOverlayEvent.class, this::drawCover);
        if (ctx.game().visuals() != null) ctx.game().visuals().actionBar(() -> System.currentTimeMillis() < statusUntil ? status : null);
    }

    @Override
    public void onDisable() {
        Run r = run;
        if (r != null) {
            r.stopped = true;
            run = null;
        }
    }

    // ------------------------------------------------------------------ the command

    private void command(CommandCall call) throws CommandException {
        List<String> args = call.args();
        if (args.isEmpty()) throw CommandException.usage();
        String first = args.get(0).toLowerCase(Locale.ROOT);
        if (first.equals("last") || first.equals("times")) {
            call.reply(lastTimes == null ? "No /req yet." : "Last /req" + Style.SEP + lastTimes);
            return;
        }
        if (first.equals("stop") || first.equals("cancel")) {
            Run r = run;
            if (r == null) call.reply("Not queuing a map.");
            else stop(r, null);
            return;
        }
        Run r = run;
        if (r != null) throw new CommandException("Already queuing " + r.map + ": /req stop to stop");
        if (ctx.game().controls() == null) throw new CommandException("/req doesn't work on this client");
        if (!ctx.hypixel().connected()) throw new CommandException("/req works on Hypixel only");
        long wait = slowUntil - System.currentTimeMillis();
        if (wait > 0) throw new CommandException("Hypixel asked to slow down: try again in " + (wait / 1000 + 1) + "s");
        Lobby.Mode mode = Lobby.Mode.byWord(args.get(0));
        String map = String.join(" ", mode != null ? args.subList(1, args.size()) : args).trim();
        if (map.isEmpty()) throw new CommandException("Which map? /req <mode> <map>");
        if (mode == null) mode = lastMode != null ? lastMode : Lobby.Mode.DOUBLES;
        lastMode = mode;
        listLeft.clear();
        String lower = map.toLowerCase(Locale.ROOT);
        if (lower.equals("list") || lower.startsWith("list not ")) {
            List<String> list = listed(maps.get());
            if (list.isEmpty()) throw new CommandException("Your map list is empty: add maps in Map Queue's settings");
            if (lower.startsWith("list not ")) list = without(list, map.substring("list not ".length()).trim());
            java.util.Collections.shuffle(list);
            listLeft.addAll(list);
            map = listLeft.poll();
        }
        start(mode, map);
    }

    /** The map list's names: comma (or new line) separated, trimmed, no repeats. */
    static List<String> listed(String text) {
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        for (String part : (text == null ? "" : text).split("[,\\n]")) {
            String m = part.trim();
            if (!m.isEmpty()) out.putIfAbsent(m.toLowerCase(Locale.ROOT), m);
        }
        return new java.util.ArrayList<>(out.values());
    }

    /** The list without the maps that name {@code skip} (a list entry can be the start of a word: "light"), unless that leaves none. */
    static List<String> without(List<String> list, String skip) {
        String s = skip.toLowerCase(Locale.ROOT);
        List<String> out = new java.util.ArrayList<>();
        for (String m : list) {
            String e = m.toLowerCase(Locale.ROOT);
            boolean names = s.equals(e) || s.startsWith(e) || (" " + s).contains(" " + e);
            if (!names) out.add(m);
        }
        return out.isEmpty() ? list : out;
    }

    private void start(Lobby.Mode mode, String map) {
        Run r = new Run(ctx, this, mode, map);
        run = r;
        status(Style.TEXT + "Queuing " + Style.PLACE + map + Style.DIM + " (" + mode.label + ")" + Style.TEXT + "…", Run.TIMEOUT);
        Thread t = new Thread(r, "Map Queue /req");
        t.setDaemon(true);
        t.start();
    }

    /** Stops a run from outside (client thread). {@code why}: null when you stopped it yourself. */
    private void stop(Run r, String why) {
        if (run != r) return;
        listLeft.clear();
        r.stopped = true;
        finish(r, false);
        ctx.game().say("Stopped queuing " + Style.PLACE + r.map + Style.TEXT + (why == null ? "." : " (" + why + ")."));
    }

    /** From the run's thread. */
    @Override
    public void ended(Run r, String why, String done) {
        ctx.scheduler().runOnClientThread(() -> {
            if (run != r) return;
            finish(r, done != null);
            if (why != null) {
                listLeft.clear();
                if (why.equals(Lobby.SLOW_DOWN)) slowUntil = System.currentTimeMillis() + SLOW_DOWN_WAIT;
                ctx.game().say(Style.BAD + "Couldn't queue " + Style.PLACE + r.map + Style.BAD + ": " + why + ".");
            } else if (done == null && !listLeft.isEmpty()) {   // /req list: the next map on the list
                ctx.game().say(Style.PLACE + r.map + Style.TEXT + " isn't in rotation, trying " + Style.PLACE + listLeft.peek() + Style.TEXT + ".");
                start(r.mode, listLeft.poll());
                return;
            } else if (done == null) {
                ctx.game().say(Style.PLACE + r.map + Style.TEXT + " isn't in rotation for " + Style.VALUE + r.mode.label + Style.TEXT + ".");
            } else {
                status(Style.GOOD + "✔ " + Style.PLACE + done, 4000);
            }
        });
    }

    private void finish(Run r, boolean joined) {
        run = null;
        lastTimes = r.times();
        try {
            r.cleanUp(joined);
        } catch (RuntimeException e) {
            ctx.log().warn("/req clean up: " + e);
        }
        if (!joined) statusUntil = 0;
    }

    private void status(String text, long ms) {
        status = text;
        statusUntil = System.currentTimeMillis() + ms;
    }

    // ------------------------------------------------------------------ Hypixel's answers

    private void chat(ChatReceiveEvent e) {
        Run r = run;
        if (r == null || e.type() == ChatReceiveEvent.Type.ACTION_BAR) return;
        for (String line : e.message().split("\n")) {
            String why = Lobby.stops(line, r.clicked);
            if (why != null) {
                r.error = why;
                return;
            }
        }
    }

    @Override public int worlds() { return worlds.get(); }

    @Override public Location location() { return ctx.hypixel().location(); }

    // ------------------------------------------------------------------ the cover

    private void drawCover(RenderOverlayEvent e) {
        Run r = run;
        if (r == null || !cover.get()) return;
        Draw d = ctx.game().draw();
        int w = e.width(), h = e.height();
        d.rect(0, 0, w, h, 0xFF0F1115);
        String title = "Queuing " + Lobby.strip(r.map), step = r.mode.label + " · " + r.step;
        int fh = d.fontHeight();
        d.text(title, (w - d.textWidth(title)) / 2f, h / 2f - fh - 2, 0xFFFFFFFF);
        d.text("§7" + step, (w - d.textWidth(step)) / 2f, h / 2f + 3, 0xFFAAAAAA);
        String hint = "Esc to stop";
        d.text("§8" + hint, (w - d.textWidth(hint)) / 2f, h - fh - 6, 0xFF555555);
    }
}
