// ./deck bench [runs] [x y]: how smooth Deck's edit-mode transition is, from HWUI frame stats.
//
// Long-presses an empty grid gap at (x, y) (screen px, default 650 372) to enter edit mode, records
// the frames, presses Back to leave, records again. Repeats [runs] times (default 5).
// Read-only for the layout: it never taps a widget. Make sure (x, y) is a gap on the current page.
// Stops (rather than pressing Back on the wrong screen) unless Deck mode is showing, and only presses
// Back once the edit toolbar's Done button (white, bottom right) is on screen.
// The pixel checks are for the Retroid Pocket 5's 1920x1080 screen.

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Bench {
    static final String PKG = "dev.ryly.deck";
    static final double WINDOW = 400; // ms after the first frame that the animation runs in

    final Deck.Device d;
    final boolean frames;

    Bench(Deck.Device d, boolean frames) { this.d = d; this.frames = frames; }

    static void command(List<String> args, Deck.Options o) throws Exception {
        if (args.size() != 0 && args.size() != 1 && args.size() != 3) throw new Deck.Fail("usage: ./deck bench [runs] [x y]");
        int runs = args.isEmpty() ? 5 : number(args.get(0));
        int x = args.size() == 3 ? number(args.get(1)) : 650, y = args.size() == 3 ? number(args.get(2)) : 372;
        Deck.Device d = Deck.target(o.onto);
        Deck.takeDeviceLock("bench");
        Bench b = new Bench(d, o.frames);

        Deck.step(Deck.verbs("measuring") + " edit mode on " + Deck.device(d) + " " + Deck.paint(Deck.DIM, "(" + runs + " runs at " + x + ", " + y + ")"));
        if (!b.onDeck()) throw new Deck.Fail("Deck mode isn't showing; open it first.");
        b.shell("input", "tap", "" + x, "" + y); // wakes the dimmed deck; a tap on a gap only clears the selection
        Thread.sleep(1000);
        for (int i = 0; i < runs; i++) {
            b.shell("dumpsys", "gfxinfo", PKG, "reset");
            b.shell("input", "swipe", "" + x, "" + y, "" + x, "" + y, "700"); // long press: enter edit mode
            Thread.sleep(1200);
            b.stats("enter");
            if (!b.editing()) throw new Deck.Fail("Edit mode didn't open; stopping.");
            b.shell("dumpsys", "gfxinfo", PKG, "reset");
            b.shell("input", "keyevent", "BACK"); // leave edit mode
            Thread.sleep(1200);
            b.stats("exit");
            if (!b.onDeck() || b.editing()) throw new Deck.Fail("Not back in Deck mode; stopping.");
        }
    }

    static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new Deck.Fail("not a number: " + s);
        }
    }

    String shell(String... args) throws Exception {
        String[] all = new String[args.length + 1];
        all[0] = "shell";
        System.arraycopy(args, 0, all, 1, args.length);
        return Deck.adbOutput(d, all);
    }

    boolean onDeck() throws Exception { return pixel(960, 20)[1] < 8; }       // Deck mode's background is pure black

    boolean editing() throws Exception { return pixel(1700, 950)[0] > 240; }  // the white Done button

    // The darkest and brightest channel (0-255) of one screen pixel, from a raw screencap.
    int[] pixel(int x, int y) throws Exception {
        byte[] raw = Deck.captureBytes(Deck.adbArgs(d, "exec-out", "screencap"));
        ByteBuffer head = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int w = head.getInt(0), h = head.getInt(4);
        int header = raw.length - 16 == w * h * 4 ? 16 : 12; // newer Android adds a color space
        int at = header + (y * w + x) * 4;
        if (raw.length < 12 || at + 3 > raw.length) throw new Deck.Fail("couldn't read the screen");
        int r = raw[at] & 0xff, g = raw[at + 1] & 0xff, b = raw[at + 2] & 0xff;
        return new int[] {Math.min(r, Math.min(g, b)), Math.max(r, Math.max(g, b))};
    }

    // Summarizes the frames recorded since the last reset. The first frame is the one that reacts
    // to the switch; the animation runs in the WINDOW ms after it.
    //   stall  time from that first frame's vsync until it was done drawing (composing the new mode)
    //   shown  frames finished within the window, out of the vsyncs it spans
    //   gap    longest time between two finished frames in the window (16.7 ms is perfectly smooth)
    //   ui/rt  median main-thread and render-thread time per animation frame
    // --frames also prints every frame.
    void stats(String label) throws Exception {
        System.out.print(summarize(label, shell("dumpsys", "gfxinfo", PKG, "framestats"), frames));
    }

    static String summarize(String label, String framestats, boolean frames) {
        StringBuilder out = new StringBuilder();
        List<double[]> f = new ArrayList<>(); // intended vsync, completed, ui, rt (ms)
        double vsync = 0;
        boolean inside = false;
        Map<String, Integer> col = null;
        for (String line : framestats.split("\\R")) {
            if (line.startsWith("---PROFILEDATA---")) { inside = !inside; col = null; continue; }
            if (!inside) continue;
            String[] v = line.split(",");
            if (col == null) {
                col = new HashMap<>();
                for (int i = 0; i < v.length; i++) col.put(v[i].trim(), i);
                continue;
            }
            if (!col.containsKey("Flags") || v.length <= col.get("FrameCompleted") || !v[col.get("Flags")].trim().equals("0")) continue;
            double iv = ns(v, col, "IntendedVsync"), done = ns(v, col, "FrameCompleted");
            double queued = ns(v, col, "SyncQueued"), input = ns(v, col, "HandleInputStart");
            f.add(new double[] {iv, done, queued - input, done - queued});
            if (col.containsKey("FrameInterval")) vsync = ns(v, col, "FrameInterval");
        }
        if (f.size() < 2) return String.format("%-6s too few frames (%d)%n", label, f.size());
        if (vsync <= 0 || vsync > 100) vsync = 16.67;
        double[] first = f.get(0);
        double gap = 0, last = first[1];
        List<Double> ui = new ArrayList<>(), rt = new ArrayList<>();
        for (int i = 0; i < f.size(); i++) {
            double[] fr = f.get(i);
            if (frames) {
                out.append(String.format("    +%6.1f ms  ui %5.1f  rt %5.1f  total %5.1f%n", fr[0] - first[0], fr[2], fr[3], fr[1] - fr[0]));
            }
            if (i == 0 || fr[1] > first[0] + WINDOW) continue;
            ui.add(fr[2]);
            rt.add(fr[3]);
            gap = Math.max(gap, fr[1] - last);
            last = fr[1];
        }
        out.append(String.format("%-6s stall %5.1f ms  shown %2d/%2d  gap %5.1f ms  ui %4.1f  rt %4.1f ms%n",
                label, first[1] - first[0], ui.size(), (int) (WINDOW / vsync), gap, median(ui), median(rt)));
        return out.toString();
    }

    static double ns(String[] v, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        return i == null || i >= v.length ? 0 : Long.parseLong(v[i].trim()) / 1e6;
    }

    static double median(List<Double> values) {
        if (values.isEmpty()) return 0;
        double[] a = values.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(a);
        return a[(a.length + 1) / 2 - 1];
    }
}
