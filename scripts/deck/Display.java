// ./deck set-aspect and ./deck mirror: test Deck at other screen shapes and sizes.
//
// set-aspect uses Android's `wm size` to pillarbox or letterbox the device's own display natively
// (preserving the panel's natural portrait/landscape orientation), and `reset` puts it back.
// mirror wraps scrcpy; with --aspect, --size, --dpi or --new-display it creates a virtual display
// of that shape and starts the app on it, without changing the device's physical screen.

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Display {
    private static final Pattern RATIO = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*:\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern SIZE = Pattern.compile("(\\d+)\\s*[xX×]\\s*(\\d+)");
    private static final Pattern PHYS_SIZE = Pattern.compile("Physical size:\\s*(\\d+)x(\\d+)");
    private static final Pattern OVERRIDE_SIZE = Pattern.compile("Override size:\\s*(\\d+)x(\\d+)");
    private static final Pattern PHYS_DENSITY = Pattern.compile("Physical density:\\s*(\\d+)");

    record Dimensions(int w, int h) {
        int longSide() { return Math.max(w, h); }
        int shortSide() { return Math.min(w, h); }
        boolean portrait() { return h > w; }
        String format() { return w + "x" + h; }
        String landscape() { return longSide() + "x" + shortSide(); }
    }

    static void setAspect(String arg, Deck.Options o) throws Exception {
        Deck.Device d = o.tv ? Deck.tvTargets(o.onto).get(0) : Deck.target(o.onto);
        String wm = Deck.adbOutput(d, "shell", "wm", "size");
        Dimensions physical = parseFirst(PHYS_SIZE, wm);
        if (physical == null) throw new Deck.Fail("couldn't read display size from " + d.name());
        Dimensions override = parseFirst(OVERRIDE_SIZE, wm);

        if (arg == null) {
            Dimensions active = override != null ? override : physical;
            System.out.println(Deck.device(d) + ": " + active.landscape() + " (" + ratioLabel(active) + ")"
                    + (override != null ? " " + Deck.paint(Deck.DIM, "[override " + override.format() + ", physical " + physical.format() + "]")
                            : " " + Deck.paint(Deck.DIM, "[physical " + physical.format() + "]")));
            return;
        }

        if (arg.equalsIgnoreCase("reset") || arg.equalsIgnoreCase("native")) {
            Deck.takeDeviceLock("set-aspect reset", o.tv);
            Deck.step(Deck.verbs("resetting") + " display size on " + Deck.device(d)
                    + " " + Deck.paint(Deck.DIM, "(" + physical.landscape() + ")"));
            Deck.exec(Deck.adbArgs(d, "shell", "wm", "size", "reset"));
            return;
        }

        Dimensions target = resolveTarget(arg, physical);
        // Match the panel's natural orientation so portrait-native handhelds (e.g. 1080x1920) stay
        // pillarboxed in landscape rather than flipping natural orientation.
        Dimensions nativeOrder = physical.portrait()
                ? new Dimensions(target.shortSide(), target.longSide())
                : new Dimensions(target.longSide(), target.shortSide());

        Deck.takeDeviceLock("set-aspect " + arg, o.tv);
        Deck.step(Deck.verbs("setting") + " display on " + Deck.device(d) + " to "
                + Deck.paint(Deck.YELLOW, target.landscape()) + " "
                + Deck.paint(Deck.DIM, "(" + ratioLabel(target) + ", wm size " + nativeOrder.format() + ")"));
        Deck.exec(Deck.adbArgs(d, "shell", "wm", "size", nativeOrder.format()));
    }

    static void mirror(String arg, Deck.Options o) throws Exception {
        String aspect = o.aspect;
        String size = o.size;
        Deck.App app = Deck.App.DECK;
        if (arg != null) {
            if (isRatio(arg)) {
                if (aspect != null) throw new Deck.Fail("aspect ratio given twice: " + aspect + " and " + arg);
                aspect = arg;
            } else if (isSize(arg)) {
                if (size != null) throw new Deck.Fail("size given twice: " + size + " and " + arg);
                size = arg;
            } else {
                app = Deck.App.of(arg);
                if (app == Deck.App.DESKTOP) throw new Deck.Fail("mirror is for Android devices, not desktop");
            }
        }

        boolean tv = o.tv || app == Deck.App.TV;
        Deck.Device d = tv ? Deck.tvTargets(o.onto).get(0) : Deck.target(o.onto);
        boolean virtual = o.newDisplay || aspect != null || size != null || o.dpi > 0;

        List<String> cmd = new ArrayList<>();
        cmd.add("scrcpy");
        cmd.add("-s");
        cmd.add(d.serial());

        String detail;
        if (virtual) {
            Dimensions physical = parseFirst(PHYS_SIZE, Deck.adbOutput(d, "shell", "wm", "size"));
            if (physical == null) throw new Deck.Fail("couldn't read display size from " + d.name());
            Dimensions dim = resolveMirrorSize(size, aspect, physical);
            int dpi = o.dpi > 0 ? o.dpi : physicalDensity(d);
            String spec = dim.format() + (dpi > 0 ? "/" + dpi : "");
            cmd.add("--new-display=" + spec);
            if (app == Deck.App.DECK || app == Deck.App.TV) {
                cmd.add("--start-app=" + app.pkg);
            }
            detail = "new display " + spec + " (" + ratioLabel(dim) + ")";
        } else {
            detail = "main display";
        }
        cmd.addAll(o.extra);

        Deck.step(Deck.verbs("mirroring") + " " + Deck.device(d) + " " + Deck.paint(Deck.DIM, "(" + detail + ")"));
        if (Deck.dryRun) {
            System.out.println("+ " + Deck.show(cmd));
            return;
        }
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(Deck.root.toFile()).inheritIO();
        // Ensure scrcpy uses the same adb binary Deck found (even if platform-tools isn't on PATH).
        String adb = Deck.adb();
        if (!adb.equals("adb")) pb.environment().put("ADB", adb);
        int code;
        try {
            code = pb.start().waitFor();
        } catch (IOException e) {
            throw new Deck.Fail("scrcpy not found. Install scrcpy to use ./deck mirror.");
        }
        if (code != 0) throw new Deck.Fail("scrcpy exited with code " + code, code);
    }

    // ---- Sizing math ----

    static boolean isRatio(String s) { return RATIO.matcher(s.trim()).matches(); }

    static boolean isSize(String s) { return SIZE.matcher(s.trim()).matches(); }

    private static Dimensions resolveTarget(String spec, Dimensions physical) {
        if (isRatio(spec)) return fitAspect(new Dimensions(physical.longSide(), physical.shortSide()), parseRatio(spec));
        if (isSize(spec)) return parseExactSize(spec);
        throw new Deck.Fail("invalid aspect or size '" + spec + "': use W:H (e.g. 4:3, 3:2, 1:1), WxH (e.g. 1440x1080), or reset");
    }

    private static Dimensions resolveMirrorSize(String size, String aspect, Dimensions physical) {
        if (size == null) {
            Dimensions box = new Dimensions(physical.longSide(), physical.shortSide());
            return aspect != null ? fitAspect(box, parseRatio(aspect)) : box;
        }
        if (isSize(size)) {
            Dimensions box = parseExactSize(size);
            return aspect != null ? fitAspect(box, parseRatio(aspect)) : box;
        }
        int shortPx = Bench.number(size);
        if (shortPx < 240) throw new Deck.Fail("--size must be at least 240 px (got " + size + ")");
        double r = aspect != null ? parseRatio(aspect) : (double) physical.longSide() / physical.shortSide();
        return r >= 1.0 ? new Dimensions(even(shortPx * r), even(shortPx))
                : new Dimensions(even(shortPx), even(shortPx / r));
    }

    private static double parseRatio(String spec) {
        Matcher m = RATIO.matcher(spec.trim());
        if (!m.matches()) throw new Deck.Fail("invalid aspect ratio '" + spec + "': use W:H (e.g. 4:3)");
        double w = Double.parseDouble(m.group(1)), h = Double.parseDouble(m.group(2));
        if (w <= 0 || h <= 0) throw new Deck.Fail("aspect ratio must be positive: " + spec);
        return w / h;
    }

    private static Dimensions parseExactSize(String spec) {
        Matcher m = SIZE.matcher(spec.trim());
        if (!m.matches()) throw new Deck.Fail("invalid size '" + spec + "': use WxH (e.g. 1440x1080)");
        int w = Integer.parseInt(m.group(1)), h = Integer.parseInt(m.group(2));
        if (w < 240 || h < 240) throw new Deck.Fail("size must be at least 240x240 (got " + spec + ")");
        return new Dimensions(w, h);
    }

    // Fits target ratio `r = w / h` inside `box` (pillarboxing or letterboxing), rounded to even px.
    private static Dimensions fitAspect(Dimensions box, double r) {
        double boxR = (double) box.w / box.h;
        int w, h;
        if (boxR > r) {
            h = box.h;
            w = even(h * r);
        } else {
            w = box.w;
            h = even(w / r);
        }
        return new Dimensions(Math.max(240, Math.min(w, box.w)), Math.max(240, Math.min(h, box.h)));
    }

    private static int even(double v) {
        return Math.max(2, (int) (Math.round(v / 2.0) * 2));
    }

    private static Dimensions parseFirst(Pattern p, String out) {
        Matcher m = p.matcher(out);
        if (!m.find()) return null;
        return new Dimensions(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
    }

    private static int physicalDensity(Deck.Device d) throws Exception {
        Matcher m = PHYS_DENSITY.matcher(Deck.adbOutput(d, "shell", "wm", "density"));
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String ratioLabel(Dimensions d) {
        int a = d.longSide(), b = d.shortSide();
        int g = gcd(a, b);
        int rw = a / g, rh = b / g;
        if (rw <= 32 && rh <= 32) return rw + ":" + rh;
        return String.format(Locale.ROOT, "%.2f:1", (double) a / b);
    }

    private static int gcd(int a, int b) {
        while (b != 0) { int t = a % b; a = b; b = t; }
        return Math.max(1, a);
    }
}
