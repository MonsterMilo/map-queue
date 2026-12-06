package mapqueue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import prism.api.Draw;
import prism.api.Plugin;
import prism.api.PluginContext;
import prism.api.command.Command;
import prism.api.command.CommandCall;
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
 * {@link Run}). It only runs when you type it, only in lobbies, and covers the screen while it works.
 * Event handlers run on the client thread except the packet one, which only counts server changes.
 */
public final class MapQueuePlugin implements Plugin, Run.Owner {
    private static final int ESC = 1;

    private PluginContext ctx;
    private Setting<Boolean> cover;
    private final AtomicInteger worlds = new AtomicInteger();

    private volatile Run run;
    private volatile Lobby.Mode seenMode, lastMode;
    private volatile String lastTimes;
    /** The action bar line and until when it shows. */
    private volatile String status;
    private volatile long statusUntil;

    @Override
    public void onEnable(PluginContext ctx) {
        this.ctx = ctx;
        cover = ctx.settings().section("req", "/req").toggle("cover", "Cover the screen", true)
                .describe("Hides the game behind a plain screen while /req works");
        ctx.commands().register(Command.builder("req")
                .description("Queues a Bed Wars map from the lobby")
                .usage("<map> | random | <mode> <map> | stop | last")
                .executes(this::command)
                .build());
        ctx.events().on(PacketReceiveEvent.class, e -> {
            if ("S07PacketRespawn".equals(e.name()) || "S01PacketJoinGame".equals(e.name())) worlds.incrementAndGet();
        });
        ctx.events().on(LocationEvent.class, e -> {
            Location l = e.location();
            Lobby.Mode m = l != null && l.is("BEDWARS") ? Lobby.Mode.byLocation(l.mode()) : null;
            if (m != null) seenMode = m;
        });
        ctx.events().on(ChatReceiveEvent.class, this::chat);
        ctx.events().on(ChatSendEvent.class, e -> {
            Run r = run;
            String typed = e.message() == null ? "" : e.message().trim();
            if (r != null && Lobby.MOVES.matcher(typed).find()) stop(r, "Stopped (you typed " + typed.split(" ")[0] + ")");
        });
        ctx.events().on(KeyEvent.class, e -> {
            Run r = run;
            if (r != null && e.pressed() && e.key() == ESC) stop(r, "Stopped");
        });
        ctx.events().on(DisconnectEvent.class, e -> ctx.scheduler().runOnClientThread(() -> {
            Run r = run;
            if (r != null) stop(r, "You disconnected");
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

    private void command(CommandCall call) {
        List<String> args = call.args();
        if (args.isEmpty()) {
            call.reply("§f/req <map>§7, §f/req random§7 or §f/req <mode> <map>§7 (solo, doubles, 3s, 4s, 4v4)");
            return;
        }
        String first = args.get(0).toLowerCase(java.util.Locale.ROOT);
        if (first.equals("last") || first.equals("times")) {
            call.reply(lastTimes == null ? "No /req yet" : "Last /req: §f" + lastTimes);
            return;
        }
        if (first.equals("stop") || first.equals("cancel")) {
            Run r = run;
            if (r == null) call.reply("Not queuing a map");
            else stop(r, "Stopped");
            return;
        }
        Run r = run;
        if (r != null) {
            call.reply("Already queuing §f" + r.map + "§7. §f/req stop§7 to stop");
            return;
        }
        if (ctx.game().controls() == null) {
            call.error("/req needs a newer Prism");
            return;
        }
        Location here = ctx.hypixel().location();
        if (here != null && here.inGame()) {
            call.error("/req works from a lobby");
            return;
        }
        Lobby.Mode mode = Lobby.Mode.byWord(args.get(0));
        String map = String.join(" ", mode != null ? args.subList(1, args.size()) : args).trim();
        if (map.isEmpty()) {
            call.reply("Which map? §f/req <mode> <map>");
            return;
        }
        if (mode == null) mode = seenMode != null ? seenMode : lastMode != null ? lastMode : Lobby.Mode.DOUBLES;
        lastMode = mode;
        start(mode, map);
    }

    private void start(Lobby.Mode mode, String map) {
        Run r = new Run(ctx, this, mode, map);
        run = r;
        status("§eQueuing §f" + map + " §8(" + mode.label + ")§e...", Run.TIMEOUT);
        Thread t = new Thread(r, "Map Queue /req");
        t.setDaemon(true);
        t.start();
    }

    /** Stops a run from outside (client thread). */
    private void stop(Run r, String why) {
        if (run != r) return;
        r.stopped = true;
        finish(r, false);
        say("§c/req: " + why);
    }

    /** From the run's thread. */
    @Override
    public void ended(Run r, String why, String done) {
        ctx.scheduler().runOnClientThread(() -> {
            if (run != r) return;
            finish(r, done != null);
            if (why != null) say("§c/req: " + why);
            else if (done == null) say("§f" + r.map + " §7isn't in rotation for " + r.mode.label);
            else status("§a✔ §f" + done, 4000);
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

    private void say(String line) {
        ctx.game().say(line);
        status(line, 4000);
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
        String title = "Queuing " + Lobby.strip(r.map), step = r.step;
        int fh = d.fontHeight();
        d.text(title, (w - d.textWidth(title)) / 2f, h / 2f - fh - 2, 0xFFFFFFFF);
        d.text("§7" + step, (w - d.textWidth(step)) / 2f, h / 2f + 3, 0xFFAAAAAA);
        String hint = "Esc to stop";
        d.text("§8" + hint, (w - d.textWidth(hint)) / 2f, h - fh - 6, 0xFF555555);
    }
}
