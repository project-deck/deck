// Deck's dev tool: build, install and run the apps, and the other dev tasks. Start it with ./deck
// (deck.cmd on Windows), which compiles this folder to build/deck-tool when a file changes.
// Plain Java 17, no dependencies, so it needs only the JDK and Android SDK that building Deck needs.
// Run ./deck help for the commands. Other files here: DeviceLock (./deck lock), Bench (./deck bench),
// Glyphs (./deck glyphs), Display (./deck set-aspect, ./deck mirror), Release (./deck release).

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class Deck {
    static final String HELP = """
            Build, install and run Deck's apps.

              ./deck run [app]        build, install and open it (desktop: run it here, in the foreground)
              ./deck install [app]    build and install it, without opening it
                                      (desktop: install it for this user and start it)
              ./deck build [app]      build it only
              ./deck uninstall [app]  remove it from the device, with its data (desktop: from this computer)
              ./deck logs [app]       follow its log on the device (Ctrl+C stops)
              ./deck stop desktop     quit the running desktop app
              ./deck pick [device]    choose the default device, from a list or by name
              ./deck devices          list connected devices and the names that match them

            Other tasks
              ./deck lock [status]    who's testing on the deck. Agents take turns with:
                ./deck lock acquire [--wait SECS] [--note TEXT]   take it, or renew your hold
                ./deck lock release [--force]                     give it back
                                      --tv: the TV's lock instead (DeckTV's test device)
              ./deck bench [runs] [x y]   measure the edit-mode animation (Deck mode open, x y on a gap).
                                      --frames lists every frame
              ./deck set-aspect [RATIO|WxH|reset]   override the device's display aspect ratio via wm size
                                      (e.g. 4:3, 3:2, 1:1, 1440x1080, reset; omit to print current)
              ./deck mirror [app|RATIO]   mirror the device with scrcpy. With --aspect, --size, --dpi or
                                      --new-display, opens a virtual display and starts the app on it
                                      (pass extra scrcpy flags after --)
              ./deck glyphs ICONS.JSON    regenerate the widget glyphs from scripts/glyphs.txt
              ./deck release          what changed since each app's last release
              ./deck release APP VERSION  tag a release (deck, keyboard or tv; deck includes the
                                      desktop app) and push the tag. GitHub builds it as a draft
                                      release, to write notes for and publish

            Apps: deck (the default), keyboard, tv (DeckTV), desktop

            Options
              -t, --type dev|release  build type (default: dev)
              -o, --onto DEVICE       use this device instead of the default. Several: rp5,p10p. Every one: all
              --no-build              install or run the last build, without building
              --no-setup              keep the device's settings as they are. Without it, install and run
                                      grant the app's permissions and make it the default: Deck the Home
                                      app, Deck Keyboard the keyboard, DeckTV's Home button on (its
                                      accessibility service) (desktop: the app menu and autostart;
                                      on macOS, start at login).
                                      With it, only a default the app already was is kept, as an update
                                      can undo it.
              --clear-data            delete the app's data before installing (asks first)
              -y, --yes               don't ask before deleting data
              -n, --dry-run           show what would run, without building or installing
              -a, --aspect W:H        aspect ratio for mirror (e.g. 4:3, 3:2, 1:1)
              -s, --size WxH|H        virtual display size for mirror (e.g. 1440x1080, or short side like 720)
              --dpi N                 virtual display density for mirror (default: device's physical dpi)
              --new-display           open a virtual display in mirror even at the device's native size

            DEVICE is any of: the model's initials (rp5, p10p), the device or product name
            (kona, blazer), the start of either (b), or the adb serial. ./deck devices shows them.
            DECK_DEVICE sets the device the same way, for one terminal.
            tv goes onto Google TV devices only: the one connected, unless --onto names one.
            On Linux, the Android apps build in RAM (/tmp) while there's plenty, to spare the SSD, so a
            restart clears those builds. DECK_BUILD=disk builds them in build/ instead.
            On Windows, use deck.cmd instead of ./deck.""";

    static final String OS = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    static final boolean WINDOWS = OS.startsWith("windows");
    static final boolean MAC = OS.contains("mac");

    static Path root;
    static boolean dryRun;

    public static void main(String[] args) {
        try {
            root = findRoot();
            run(args);
        } catch (Fail f) {
            if (!f.getMessage().isEmpty()) System.err.println("deck: " + f.getMessage());
            System.exit(f.code);
        } catch (Exception e) {
            System.err.println("deck: " + e);
            System.exit(1);
        }
    }

    // ---- Commands ----

    enum App {
        DECK("deck", ":app", "app", "Deck", "dev.ryly.deck"),
        KEYBOARD("keyboard", ":keyboard", "keyboard", "Deck Keyboard", "dev.ryly.deck.keyboard"),
        TV("tv", ":tv", "tv", "DeckTV", "dev.ryly.deck.tv"),
        DESKTOP("desktop", ":desktop", "desktop", "the desktop app", null);

        final String id, module, dir, title, pkg;

        App(String id, String module, String dir, String title, String pkg) {
            this.id = id; this.module = module; this.dir = dir; this.title = title; this.pkg = pkg;
        }

        static App of(String s) {
            for (App a : values()) if (a.id.equals(s)) return a;
            throw new Fail("unknown app '" + s + "': use deck, keyboard, tv or desktop");
        }
    }

    static final class Options {
        String type = "dev", onto, note, aspect, size;
        boolean build = true, setup = true, clearData, yes, force, frames, tv, newDisplay;
        int lockWait, dpi;
        final List<String> extra = new ArrayList<>();

        boolean release() { return type.equals("release"); }
    }

    static void run(String[] args) throws Exception {
        List<String> words = new ArrayList<>();
        Options o = new Options();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i], value = null;
            if (arg.equals("--")) {
                for (int j = i + 1; j < args.length; j++) o.extra.add(args[j]);
                break;
            }
            if (arg.startsWith("--") && arg.contains("=")) {
                value = arg.substring(arg.indexOf('=') + 1);
                arg = arg.substring(0, arg.indexOf('='));
            }
            switch (arg) {
                case "-t", "--type" -> o.type = value != null ? value : valueAfter(args, ++i, arg);
                case "-o", "--onto" -> o.onto = value != null ? value : valueAfter(args, ++i, arg);
                case "-a", "--aspect" -> o.aspect = value != null ? value : valueAfter(args, ++i, arg);
                case "-s", "--size" -> o.size = value != null ? value : valueAfter(args, ++i, arg);
                case "--dpi" -> o.dpi = Bench.number(value != null ? value : valueAfter(args, ++i, arg));
                case "--new-display" -> o.newDisplay = true;
                case "--no-build" -> o.build = false;
                case "--no-setup" -> o.setup = false;
                case "--clear-data" -> o.clearData = true;
                case "-y", "--yes" -> o.yes = true;
                case "--wait" -> o.lockWait = Bench.number(value != null ? value : valueAfter(args, ++i, arg));
                case "--note" -> o.note = value != null ? value : valueAfter(args, ++i, arg);
                case "--force" -> o.force = true;
                case "--frames" -> o.frames = true;
                case "--tv" -> o.tv = true;
                case "-n", "--dry-run" -> dryRun = true;
                case "-h", "--help" -> words.add(0, "help");
                default -> {
                    if (arg.startsWith("-")) throw new Fail("unknown option " + arg + " (see ./deck help)");
                    words.add(arg);
                }
            }
        }
        if (!o.type.equals("dev") && !o.type.equals("release")) throw new Fail("--type is dev or release, not '" + o.type + "'");

        String command = words.isEmpty() ? "help" : words.get(0);
        List<String> after = words.isEmpty() ? List.of() : words.subList(1, words.size());
        String rest = after.isEmpty() ? null : after.get(0);
        if (after.size() > 1 && !command.equals("bench") && !command.equals("release")) {
            throw new Fail("too many arguments: " + String.join(" ", after.subList(1, after.size())));
        }

        switch (command) {
            case "lock" -> DeviceLock.command(rest, o);
            case "bench" -> Bench.command(after, o);
            case "set-aspect" -> Display.setAspect(rest, o);
            case "mirror" -> Display.mirror(rest, o);
            case "glyphs" -> Glyphs.command(after);
            case "release" -> Release.command(after, o);
            case "help" -> System.out.println(HELP);
            case "pick", "device" -> pick(rest);
            case "devices" -> {
                if (rest != null) throw new Fail("devices takes no arguments");
                listDevices();
            }
            case "build", "run", "install", "stop", "uninstall", "logs" -> {
                App app = App.of(rest != null ? rest : "deck");
                if (app == App.DESKTOP) desktop(command, o);
                else android(app, command, o);
            }
            default -> throw new Fail("unknown command '" + command + "' (see ./deck help)");
        }
    }

    // A heading for each step, so it's clear what's happening while Gradle and adb print.
    static void step(String text) {
        System.out.println(paint(DIM, "->") + " " + text);
        System.out.flush();
    }

    // ---- Colors, in a terminal only. NO_COLOR turns them off, FORCE_COLOR on (as in most tools). ----

    static final String BOLD_CYAN = "1;36", MAGENTA = "35", YELLOW = "33", GREEN = "1;32", DIM = "2";
    static final boolean COLOR = System.getenv("NO_COLOR") == null
            && (System.getenv("FORCE_COLOR") != null || (interactive() && !"dumb".equals(System.getenv("TERM"))));

    static String paint(String code, String text) { return COLOR ? "\033[" + code + "m" + text + "\033[0m" : text; }

    // Verbs, joined as "Building, installing and opening": each verb colored, the joins plain.
    static String verbs(String... words) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            if (i > 0) out.append(i == words.length - 1 ? " and " : ", ");
            out.append(paint(BOLD_CYAN, i == 0 ? capitalize(words[i]) : words[i]));
        }
        return out.toString();
    }

    static String app(String name) { return paint(MAGENTA, name); }

    static String type(String type) { return paint(YELLOW, "(" + type + ")"); }

    static String device(Device d) { return paint(GREEN, d.name()) + " " + paint(DIM, "(" + d.link() + ")"); }

    static String valueAfter(String[] args, int i, String option) {
        if (i >= args.length || args[i].startsWith("-")) throw new Fail(option + " needs a value");
        return args[i];
    }

    // ---- Android apps ----

    static final String IME = "dev.ryly.deck.keyboard/.KeyboardService";

    static void android(App app, String command, Options o) throws Exception {
        if (command.equals("stop")) throw new Fail("stop is for the desktop app only");
        if (command.equals("logs")) { logs(app, o); return; }
        // Find the devices first, so a missing device or a question doesn't wait for the build.
        List<Device> devices = command.equals("build") ? List.of() : app == App.TV ? tvTargets(o.onto) : targets(o.onto);
        if (command.equals("uninstall")) { uninstall(app, devices, o); return; }
        if (o.clearData) {
            List<Device> installed = devices.stream().filter(d -> installed(d, app)).toList();
            if (!installed.isEmpty()) {
                confirm(o, "Delete all of " + app(app.title) + "'s data on " + names(installed)
                        + (app == App.DECK ? " (its layout, settings and pairings)" : app == App.TV ? " (its Home order)" : "") + "?");
            }
        }

        String what = app(app.title) + " " + type(o.type);
        List<String> doing = new ArrayList<>();
        if (o.build) doing.add("building");
        if (!devices.isEmpty()) doing.add("installing");
        if (command.equals("run") && (app == App.DECK || app == App.TV)) doing.add("opening");
        if (!doing.isEmpty()) {
            step(verbs(doing.toArray(String[]::new)) + " " + what + (devices.isEmpty() ? "" : " onto " + names(devices)));
        }
        if (o.build) {
            startRamBuilds();
            gradle(app.module + ":assemble" + capitalize(o.type));
        }
        Path ram = ramBuilds();
        Path onDisk = root.resolve(app.dir).resolve("build/outputs/apk").resolve(o.type);
        Path apk = (ram != null ? ram.resolve(app.dir).resolve("outputs/apk").resolve(o.type) : onDisk)
                .resolve(app.dir + "-" + o.type + ".apk");
        if (!dryRun && !Files.isRegularFile(apk)) {
            throw new Fail(o.build ? "the build made no " + shown(apk)
                    : "there's no " + o.type + " build; run without --no-build");
        }
        // Once a restart clears the RAM, --no-build must not find an older build here.
        if (o.build && ram != null && !dryRun) deleteTree(onDisk);
        if (devices.isEmpty()) {
            step(verbs("built") + " " + paint(DIM, shown(apk)));
            return;
        }

        takeDeviceLock("install " + app.id + " " + o.type, app == App.TV);
        for (Device d : devices) installOnto(app, d, apk, command.equals("run"), o);
    }

    static void installOnto(App app, Device d, Path apk, boolean open, Options o) throws Exception {
        // What the app is on this device now, so an update or --clear-data doesn't undo it.
        boolean wasInstalled = installed(d, app);
        boolean wasHome = app == App.DECK && wasInstalled && isHome(d);
        String imes = app == App.KEYBOARD ? secure(d, "enabled_input_methods") : "";
        boolean wasEnabled = wasInstalled && imes.contains(IME);
        boolean wasKeyboard = wasInstalled && secure(d, "default_input_method").equals(IME);
        boolean wasHomeButton = app == App.TV && wasInstalled && accessibilityServices(d).contains(TV_HOME_SERVICE);

        if (o.clearData && wasInstalled) {
            step(verbs("deleting") + " " + app(app.title) + "'s data on " + device(d));
            exec(adbArgs(d, "shell", "pm", "clear", app.pkg));
        }

        step(verbs("installing") + " onto " + device(d));
        // DeckTV with its baseline profile, so it's compiled as a Play Store install is. Without it,
        // an adb install runs uncompiled at first and drops frames while it scrolls.
        Path profile = app == App.TV ? baselineProfile(apk, d) : null;
        List<String> install = new ArrayList<>(List.of(profile != null ? "install-multiple" : "install", "-r"));
        if (o.setup) install.add("-g"); // grant the permissions it asks for
        install.add(apk.toString());
        if (profile != null) install.add(profile.toString());
        Result r = execShowing(adbArgs(d, install.toArray(String[]::new)));
        if (!dryRun && (r.code != 0 || !r.out.contains("Success"))) throw new Fail(installHint(app, d, r.out));

        if (app == App.TV) {
            setUpTv(d, open, o.setup || wasHomeButton, wasHomeButton);
        } else if (app == App.DECK) {
            if ((o.setup || wasHome) && (dryRun || !isHome(d))) {
                step(verbs(wasHome ? "keeping" : "making") + " " + app("Deck") + " the Home app" + ifUndone(wasHome));
                Result set = execShowing(adbArgs(d, "shell", "cmd", "package", "set-home-activity", app.pkg + "/.MainActivity"));
                if (set.code != 0) warn("couldn't make Deck the Home app; choose it in the device's settings");
            }
            if (open) {
                step(verbs("opening") + " " + app("Deck"));
                // As Home: a plain start makes a second Deck, with its own state, beside the Home one.
                exec(adbArgs(d, "shell", "am", "start", "-a", "android.intent.action.MAIN",
                        "-c", "android.intent.category.HOME", "-n", app.pkg + "/.MainActivity"));
            }
        } else {
            boolean enable = o.setup || wasEnabled, select = o.setup || wasKeyboard;
            if (select && (dryRun || !secure(d, "default_input_method").equals(IME))) {
                step(verbs(wasKeyboard ? "keeping" : "making") + " " + app("Deck Keyboard") + " the keyboard" + ifUndone(wasKeyboard));
                enableIme(d);
                exec(adbArgs(d, "shell", "ime", "set", IME));
            } else if (enable && (dryRun || !secure(d, "enabled_input_methods").contains(IME))) {
                step(verbs("keeping") + " " + app("Deck Keyboard") + " on in the device's keyboards" + ifUndone(true));
                enableIme(d);
            }
        }
    }

    // ---- DeckTV ----

    static final String TV_HOME_SERVICE = "dev.ryly.deck.tv/dev.ryly.deck.tv.HomeService";

    // Google TV keeps its own launcher as the Home app (with it off, its setup app's recovery screen
    // takes Home), so DeckTV's Home button is an accessibility service that opens it instead
    // (tv/.../HomeService.kt). Never turn off Google's launcher or setup app to try otherwise.
    static void setUpTv(Device d, boolean open, boolean homeButton, boolean was) throws Exception {
        // Force-stopping DeckTV (and clearing its data) turns its service off, so this puts it back.
        if (homeButton && (dryRun || !accessibilityServices(d).contains(TV_HOME_SERVICE))) {
            step(verbs(was ? "keeping" : "turning on") + " " + app("DeckTV") + "'s Home button " + paint(DIM, "(its accessibility service)") + ifUndone(was));
            List<String> all = new ArrayList<>(Stream.of(accessibilityServices(d).split(":"))
                    .filter(x -> !x.isEmpty() && !x.equals(TV_HOME_SERVICE)).toList());
            all.add(TV_HOME_SERVICE);
            exec(adbArgs(d, "shell", "settings", "put", "secure", "enabled_accessibility_services", String.join(":", all)));
            exec(adbArgs(d, "shell", "settings", "put", "secure", "accessibility_enabled", "1"));
        }
        if (open) {
            step(verbs("opening") + " " + app("DeckTV"));
            // As Home, the way its Home button opens it, so there's only ever one.
            exec(adbArgs(d, "shell", "am", "start", "-a", "android.intent.action.MAIN",
                    "-c", "android.intent.category.HOME", "-n", App.TV.pkg + "/.MainActivity"));
        }
    }

    static final java.util.regex.Pattern PROFILE = java.util.regex.Pattern.compile(
            "\"minApi\"\\s*:\\s*(\\d+)\\s*,\\s*\"maxApi\"\\s*:\\s*(\\d+)\\s*,\\s*\"baselineProfiles\"\\s*:\\s*\\[\\s*\"([^\"]+)\"");

    // The build's baseline profile (.dm) for this device's Android version, from the build's
    // output-metadata.json; null if there's none.
    static Path baselineProfile(Path apk, Device d) {
        try {
            Path meta = apk.resolveSibling("output-metadata.json");
            if (!Files.isRegularFile(meta)) return null;
            int api = Integer.parseInt(adbOutput(d, "shell", "getprop", "ro.build.version.sdk").trim());
            java.util.regex.Matcher m = PROFILE.matcher(Files.readString(meta));
            while (m.find()) {
                if (api >= Integer.parseInt(m.group(1)) && api <= Long.parseLong(m.group(2))) {
                    Path dm = apk.resolveSibling(m.group(3));
                    return Files.isRegularFile(dm) ? dm : null;
                }
            }
        } catch (Exception e) {
            // No profile: a plain install still works.
        }
        return null;
    }

    // The enabled accessibility services, colon separated ("" for none; Android says "null").
    static String accessibilityServices(Device d) throws Exception {
        String s = secure(d, "enabled_accessibility_services");
        return s.equals("null") ? "" : s;
    }

    // DeckTV goes onto Google TV (Android TV) devices only: on the deck, its Home button service
    // would take over the deck's Home button. --onto or DECK_DEVICE picks one, else the one connected.
    static List<Device> tvTargets(String onto) throws Exception {
        String query = onto != null ? onto : firstSet(System.getenv("DECK_DEVICE"), System.getenv("DECK_SERIAL"));
        List<Device> chosen;
        if (query != null) {
            chosen = targets(onto);
        } else {
            List<Device> all = devices();
            chosen = physical(all.stream().filter(Device::ready).filter(Deck::isTv).toList());
            if (chosen.isEmpty()) throw new Fail("no Google TV device is connected. Connect one over Wi-Fi (adb pair, then adb connect), or use --onto.\n\n" + table(all, null));
            if (chosen.size() > 1) throw new Fail("several Google TV devices are connected; choose one with --onto.\n\n" + table(chosen, null));
        }
        for (Device d : chosen) if (!isTv(d)) throw new Fail(d.name() + " isn't a Google TV device; DeckTV only goes onto TVs");
        return chosen;
    }

    static boolean isTv(Device d) {
        try {
            return adbOutput(d, "shell", "pm", "has-feature", "android.software.leanback").trim().equals("true");
        } catch (Exception e) {
            return false;
        }
    }

    // A dry run can't know whether the install will undo a default, so it says so.
    static String ifUndone(boolean was) { return dryRun && was ? paint(DIM, " (if the install undoes it)") : ""; }

    // Android takes a moment to see a freshly installed keyboard ("Unknown input method").
    static void enableIme(Device d) throws Exception {
        for (int i = 0; i < 10 && !dryRun; i++) {
            if (adbOutput(d, "shell", "ime", "enable", IME).contains("enabled")) return;
            Thread.sleep(500);
        }
        exec(adbArgs(d, "shell", "ime", "enable", IME));
    }

    static String installHint(App app, Device d, String out) {
        String reason = out.lines().filter(l -> l.contains("INSTALL_") || l.startsWith("Failure") || l.startsWith("adb:"))
                .findFirst().orElse("adb install failed").trim();
        if (out.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")) {
            return "the " + app.title + " on " + d.name() + " is signed with another key, so it can't be updated.\n"
                    + "Remove it first (this deletes its data): ./deck uninstall " + app.id + " --onto " + d.serial;
        }
        if (out.contains("INSTALL_FAILED_USER_RESTRICTED")) {
            return "the device refused the install. Allow installing over USB in its Developer options, or accept the prompt on it.";
        }
        if (out.contains("INSTALL_FAILED_INSUFFICIENT_STORAGE")) return d.name() + " is out of storage.";
        return reason;
    }

    static void uninstall(App app, List<Device> devices, Options o) throws Exception {
        List<Device> installed = devices.stream().filter(d -> installed(d, app)).toList();
        if (installed.isEmpty()) {
            System.out.println(app.title + " isn't installed on " + names(devices) + ".");
            return;
        }
        confirm(o, "Remove " + app(app.title) + " and all its data from " + names(installed) + "?");
        takeDeviceLock("uninstall " + app.id, app == App.TV);
        for (Device d : installed) {
            step(verbs("removing") + " " + app(app.title) + " from " + device(d));
            exec(adbArgs(d, "uninstall", app.pkg));
        }
    }

    static void logs(App app, Options o) throws Exception {
        List<Device> devices = targets(o.onto);
        if (devices.size() > 1) throw new Fail("logs follows one device at a time");
        Device d = devices.get(0);
        // By user id, not process id, so the log carries on when the app restarts or is updated.
        String uid = adbOutput(d, "shell", "pm", "list", "packages", "-U", app.pkg).lines()
                .filter(l -> l.startsWith("package:" + app.pkg + " ")).map(l -> l.replaceAll(".*uid:", "").trim())
                .findFirst().orElseThrow(() -> new Fail(app.title + " isn't installed on " + d.name()));
        step(verbs("following") + " " + app(app.title) + "'s log on " + device(d) + " " + paint(DIM, "(Ctrl+C stops)"));
        exec(adbArgs(d, "logcat", "-v", "time", "--uid=" + uid));
    }

    static boolean installed(Device d, App app) {
        try {
            return adbOutput(d, "shell", "pm", "path", app.pkg).startsWith("package:");
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isHome(Device d) throws Exception {
        String out = adbOutput(d, "shell", "cmd", "package", "resolve-activity", "--brief",
                "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME");
        List<String> lines = out.lines().map(String::trim).filter(l -> !l.isEmpty()).toList();
        return !lines.isEmpty() && lines.get(lines.size() - 1).startsWith(App.DECK.pkg + "/");
    }

    static String secure(Device d, String key) throws Exception {
        return adbOutput(d, "shell", "settings", "get", "secure", key).trim();
    }

    // Asks before something that deletes data. --yes skips it; without a terminal, --yes is needed.
    static void confirm(Options o, String question) throws IOException {
        if (o.yes) return;
        if (dryRun) { System.out.println("? " + question + " (asks, unless --yes)"); return; }
        if (!interactive()) throw new Fail(question.replaceAll("\033\\[[0-9;]*m", "") + " Add --yes to confirm.");
        System.out.print(question + " [y/N] ");
        System.out.flush();
        String answer = new BufferedReader(new InputStreamReader(System.in)).readLine();
        if (answer == null || !answer.trim().toLowerCase(Locale.ROOT).startsWith("y")) throw new Fail("stopped; nothing was changed", 1);
    }

    static String names(List<Device> devices) {
        List<String> n = devices.stream().map(Deck::device).toList();
        if (n.size() == 1) return n.get(0);
        return String.join(", ", n.subList(0, n.size() - 1)) + " and " + n.get(n.size() - 1);
    }

    static void warn(String text) { System.err.println("deck: " + text); }

    // ---- Desktop app ----

    static void desktop(String command, Options o) throws Exception {
        if (o.onto != null) throw new Fail("--onto is for the Android apps; the desktop app runs on this computer");
        if (o.clearData) throw new Fail("--clear-data is for the Android apps (the desktop app keeps its pairing in " + DESKTOP_CONFIG + ")");
        if (command.equals("logs")) throw new Fail("the desktop app logs to the terminal: use ./deck run desktop");
        if (command.equals("stop")) { stopDesktop(); return; }
        if (command.equals("uninstall")) { uninstallDesktop(); return; }

        boolean release = o.release();
        Path dist = root.resolve("desktop/build/compose/binaries").resolve(release ? "main-release" : "main").resolve("app");
        if (o.build) {
            step((command.equals("build") ? verbs("building") : verbs("building", command.equals("run") ? "running" : "installing"))
                    + " " + app("the desktop app") + " " + type(o.type) + " here");
            gradle(":desktop:" + (release ? "createReleaseDistributable" : "createDistributable"));
        } else if (!dryRun && !Files.isDirectory(dist)) {
            throw new Fail("there's no " + o.type + " build of the desktop app yet; run without --no-build");
        }
        switch (command) {
            case "build" -> step(verbs("built") + " " + paint(DIM, root.relativize(dist).toString()));
            case "run" -> {
                stopDesktop(); // it holds port 47811
                Path bin = WINDOWS ? dist.resolve("Deck/Deck.exe")
                        : MAC ? dist.resolve("Deck.app/Contents/MacOS/Deck") : dist.resolve("Deck/bin/Deck");
                step(verbs("running") + " " + app("the desktop app") + " " + paint(DIM, "(Ctrl+C quits)"));
                exec(List.of(bin.toString()));
            }
            case "install" -> {
                if (MAC) installMacDesktop(dist.resolve("Deck.app"), o.setup);
                else if (WINDOWS) installWindowsDesktop(dist.resolve("Deck"), o.setup);
                else installDesktop(dist.resolve("Deck"), o.setup);
            }
            default -> throw new IllegalStateException(command);
        }
    }

    static Path xdg(String variable, String fallback) {
        String dir = System.getenv(variable);
        return dir != null && !dir.isEmpty() ? Path.of(dir) : Path.of(System.getProperty("user.home"), fallback);
    }

    static final Path DATA = xdg("XDG_DATA_HOME", ".local/share");
    static final Path INSTALL_DIR = DATA.resolve("deck-desktop");
    static final Path DESKTOP_FILE = DATA.resolve("applications/dev.ryly.deck.desktop");
    static final Path ICON_FILE = DATA.resolve("icons/hicolor/scalable/apps/dev.ryly.deck.svg");
    static final Path AUTOSTART_FILE = xdg("XDG_CONFIG_HOME", ".config").resolve("autostart/dev.ryly.deck.desktop");
    static final String DESKTOP_CONFIG = MAC ? "~/Library/Application Support/deck-desktop"
            : WINDOWS ? "%LOCALAPPDATA%\\deck-desktop" : "~/.config/deck-desktop";

    // Windows: the app in %LOCALAPPDATA%\Programs, a Start menu shortcut, and a Run value in the
    // registry to start it at login (the app's own Start at login switch writes the same value).
    static final Path WIN_INSTALL = xdg("LOCALAPPDATA", "AppData/Local").resolve("Programs/Deck");
    static final Path WIN_SHORTCUT = xdg("APPDATA", "AppData/Roaming").resolve("Microsoft/Windows/Start Menu/Programs/Deck.lnk");
    static final String WIN_RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    static final String WIN_RUN_VALUE = "Deck";

    // macOS: the app in ~/Applications (Launchpad and Spotlight find it) and a LaunchAgent to start it at login.
    static final Path MAC_APP = Path.of(System.getProperty("user.home"), "Applications/Deck.app");
    static final String MAC_AGENT_LABEL = "dev.ryly.deck.desktop";
    static final Path MAC_AGENT = Path.of(System.getProperty("user.home"), "Library/LaunchAgents/" + MAC_AGENT_LABEL + ".plist");

    // With setup off, start at login is updated only if it's there.
    static void installMacDesktop(Path app, boolean setup) throws Exception {
        boolean autostart = setup || Files.exists(MAC_AGENT);
        if (dryRun) {
            System.out.println("+ install " + app + " to " + MAC_APP + (autostart ? ", start at login" : "") + ", then start it");
            return;
        }
        stopDesktop();
        deleteTree(MAC_APP);
        Files.createDirectories(MAC_APP.getParent());
        // ditto keeps the bundle's symlinks, permissions and signature.
        runOrFail(List.of("ditto", app.toString(), MAC_APP.toString()), "copying the app failed");
        if (autostart) {
            Files.createDirectories(MAC_AGENT.getParent());
            // Started through `open`, so macOS sees Deck.app itself (its own Accessibility entry).
            Files.writeString(MAC_AGENT, """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                    <plist version="1.0">
                    <dict>
                        <key>Label</key>
                        <string>%s</string>
                        <key>ProgramArguments</key>
                        <array>
                            <string>/usr/bin/open</string>
                            <string>-a</string>
                            <string>%s</string>
                            <string>--args</string>
                            <string>--hidden</string>
                        </array>
                        <key>RunAtLoad</key>
                        <true/>
                    </dict>
                    </plist>
                    """.formatted(MAC_AGENT_LABEL, MAC_APP));
        }
        runOrFail(List.of("open", MAC_APP.toString()), "starting the app failed");
        System.out.println("Installed to " + MAC_APP + " and started."
                + (autostart ? " It starts at login (in the menu bar)." : ""));
    }

    static void runOrFail(List<String> cmd, String failure) throws Exception {
        Process p = new ProcessBuilder(cmd).inheritIO().redirectInput(ProcessBuilder.Redirect.from(nullFile())).start();
        if (p.waitFor() != 0) throw new Fail(failure + " (" + String.join(" ", cmd) + ")");
    }

    // With setup off, the app menu entry and autostart are updated only if they're there.
    static void installDesktop(Path app, boolean setup) throws Exception {
        Path bin = INSTALL_DIR.resolve("Deck/bin/Deck");
        boolean menu = setup || Files.exists(DESKTOP_FILE), autostart = setup || Files.exists(AUTOSTART_FILE);
        if (dryRun) {
            System.out.println("+ install " + app + " to " + INSTALL_DIR + (menu ? ", the app menu entry" : "")
                    + (autostart ? ", autostart" : "") + ", then start it");
            return;
        }
        stopDesktop();
        deleteTree(INSTALL_DIR);
        copyTree(app, INSTALL_DIR.resolve("Deck"));
        Files.createDirectories(ICON_FILE.getParent());
        Files.copy(root.resolve("desktop/icon.svg"), ICON_FILE, StandardCopyOption.REPLACE_EXISTING);
        String entry = """
                [Desktop Entry]
                Type=Application
                Name=Deck
                Comment=Desktop companion for the Deck macro pad
                Exec=%s%s
                Icon=%s
                Categories=Utility;
                StartupWMClass=dev-ryly-deck-desktop-MainKt
                """;
        if (menu) {
            Files.createDirectories(DESKTOP_FILE.getParent());
            Files.writeString(DESKTOP_FILE, entry.formatted(bin, "", ICON_FILE));
        }
        if (autostart) {
            Files.createDirectories(AUTOSTART_FILE.getParent());
            Files.writeString(AUTOSTART_FILE, entry.formatted(bin, " --hidden", ICON_FILE) + "X-GNOME-Autostart-enabled=true\n");
        }
        try {
            new ProcessBuilder("update-desktop-database", "-q", DESKTOP_FILE.getParent().toString())
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
        } catch (IOException ignored) {
            // Not every desktop has it, and the menu finds the entry without it.
        }
        // Started in its own session, so it outlives this terminal.
        List<String> start = onPath("setsid") ? List.of("setsid", "-f", bin.toString()) : List.of(bin.toString());
        new ProcessBuilder(start).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectInput(ProcessBuilder.Redirect.from(nullFile())).start();
        System.out.println("Installed to " + INSTALL_DIR + " and started."
                + (menu ? " It's in the app menu" + (autostart ? " and starts at login (in the tray)." : ".")
                        : autostart ? " It starts at login (in the tray)." : ""));
    }

    // With setup off, the Start menu shortcut and start at login are updated only if they're there.
    static void installWindowsDesktop(Path app, boolean setup) throws Exception {
        Path exe = WIN_INSTALL.resolve("Deck.exe");
        boolean menu = setup || Files.exists(WIN_SHORTCUT), autostart = setup || winAutostart();
        if (dryRun) {
            System.out.println("+ install " + app + " to " + WIN_INSTALL + (menu ? ", the Start menu shortcut" : "")
                    + (autostart ? ", start at login" : "") + ", then start it");
            return;
        }
        stopDesktop();
        deleteTree(WIN_INSTALL);
        copyTree(app, WIN_INSTALL);
        // A shortcut needs Windows' shell, and PowerShell is how to reach it without native code.
        // Sent encoded, so paths need no quoting on the command line.
        StringBuilder ps = new StringBuilder("$ErrorActionPreference = 'Stop'\n");
        if (menu) {
            ps.append("$s = (New-Object -ComObject WScript.Shell).CreateShortcut(").append(psQuote(WIN_SHORTCUT.toString())).append(")\n")
                    .append("$s.TargetPath = ").append(psQuote(exe.toString())).append("\n")
                    .append("$s.WorkingDirectory = ").append(psQuote(WIN_INSTALL.toString())).append("\n")
                    .append("$s.Save()\n");
        }
        if (autostart) {
            ps.append("Set-ItemProperty -Path ").append(psQuote(WIN_RUN_KEY.replace("HKCU\\", "HKCU:\\")))
                    .append(" -Name ").append(psQuote(WIN_RUN_VALUE))
                    .append(" -Value ").append(psQuote("\"" + exe + "\" --hidden")).append("\n");
        }
        if (menu || autostart) {
            String encoded = java.util.Base64.getEncoder().encodeToString(ps.toString().getBytes(StandardCharsets.UTF_16LE));
            runOrFail(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded),
                    "adding the Start menu shortcut or start at login failed");
        }
        new ProcessBuilder(exe.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectInput(ProcessBuilder.Redirect.from(nullFile())).start();
        System.out.println("Installed to " + WIN_INSTALL + " and started."
                + (menu ? " It's in the Start menu" + (autostart ? " and starts at login (in the tray)." : ".")
                        : autostart ? " It starts at login (in the tray)." : ""));
    }

    static boolean winAutostart() throws Exception {
        Process p = new ProcessBuilder("reg.exe", "query", WIN_RUN_KEY, "/v", WIN_RUN_VALUE)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        return p.waitFor() == 0;
    }

    static String psQuote(String s) { return "'" + s.replace("'", "''") + "'"; }

    static void uninstallDesktop() throws Exception {
        if (WINDOWS) {
            if (dryRun) {
                System.out.println("+ remove " + WIN_INSTALL + ", " + WIN_SHORTCUT + ", start at login");
                return;
            }
            stopDesktop();
            deleteTree(WIN_INSTALL);
            Files.deleteIfExists(WIN_SHORTCUT);
            if (winAutostart()) {
                runOrFail(List.of("reg.exe", "delete", WIN_RUN_KEY, "/v", WIN_RUN_VALUE, "/f"), "removing start at login failed");
            }
            System.out.println("Removed. Pairing and commands are kept in " + DESKTOP_CONFIG + ".");
            return;
        }
        if (MAC) {
            if (dryRun) {
                System.out.println("+ remove " + MAC_APP + ", " + MAC_AGENT);
                return;
            }
            stopDesktop();
            deleteTree(MAC_APP);
            Files.deleteIfExists(MAC_AGENT);
            System.out.println("Removed. Pairing and commands are kept in " + DESKTOP_CONFIG + ".");
            return;
        }
        if (dryRun) {
            System.out.println("+ remove " + INSTALL_DIR + ", " + DESKTOP_FILE + ", " + ICON_FILE + ", " + AUTOSTART_FILE);
            return;
        }
        stopDesktop();
        deleteTree(INSTALL_DIR);
        for (Path p : List.of(DESKTOP_FILE, ICON_FILE, AUTOSTART_FILE)) Files.deleteIfExists(p);
        System.out.println("Removed. Pairing and commands are kept in " + DESKTOP_CONFIG + ".");
    }

    // The desktop app's launcher is named Deck (Deck.exe on Windows), in any install.
    static void stopDesktop() throws Exception {
        long self = ProcessHandle.current().pid();
        List<ProcessHandle> running = ProcessHandle.allProcesses()
                .filter(p -> p.pid() != self)
                .filter(p -> p.info().command().map(c -> {
                    String name = Path.of(c).getFileName().toString();
                    return name.equals("Deck") || name.equals("Deck.exe");
                }).orElse(false))
                .toList();
        if (running.isEmpty()) return;
        if (dryRun) {
            System.out.println("+ stop the running desktop app");
            return;
        }
        System.out.println("Stopping the running desktop app");
        running.forEach(ProcessHandle::destroy);
        for (ProcessHandle p : running) {
            try {
                p.onExit().get(5, TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                p.destroyForcibly();
            }
        }
    }

    // ---- Devices ----

    record Device(String serial, String state, String model, String product, String codename, boolean usb, String serialno) {
        boolean ready() { return state.equals("device"); }

        String name() { return model.isEmpty() ? serial : model.replace('_', ' '); }

        // The same phone over USB and Wi-Fi has two adb serials but one hardware serial.
        String key() { return serialno.isEmpty() ? serial : serialno; }

        String link() { return usb ? "USB" : serial.startsWith("emulator-") ? "emulator" : "Wi-Fi"; }

        String describe() { return name() + " (" + link() + ")"; }
    }

    static final java.util.regex.Pattern WIRELESS = java.util.regex.Pattern.compile("adb-(.+)-[A-Za-z0-9]+\\._adb-tls-connect\\._tcp\\.?");

    static String knownSerialno(Device d) {
        if (d.usb || d.serial.startsWith("emulator-")) return d.serial;
        java.util.regex.Matcher m = WIRELESS.matcher(d.serial);
        return m.matches() ? m.group(1) : null;
    }

    static List<Device> devices() throws Exception {
        List<Device> found = new ArrayList<>();
        boolean listing = false;
        for (String line : capture(List.of(adb(), "devices", "-l")).split("\\R")) {
            if (line.startsWith("List of devices")) { listing = true; continue; }
            if (!listing || line.isBlank() || line.startsWith("*")) continue;
            String[] parts = line.trim().split("\\s+");
            String state = parts.length > 1 ? parts[1] : "unknown";
            if (state.equals("no")) state = "no permissions";
            Map<String, String> info = new LinkedHashMap<>();
            for (String part : parts) {
                int colon = part.indexOf(':');
                if (colon > 0) info.putIfAbsent(part.substring(0, colon), part.substring(colon + 1));
            }
            found.add(new Device(parts[0], state, info.getOrDefault("model", ""), info.getOrDefault("product", ""),
                    info.getOrDefault("device", ""), info.containsKey("usb"), ""));
        }
        // The hardware serial is in the adb name for USB and wireless debugging; only adb connect HOST:PORT
        // devices need asking. All at once, and not for long: a sleeping device mustn't hold everything up.
        List<CompletableFuture<Device>> withSerials = found.stream().map(d -> CompletableFuture.supplyAsync(() -> {
            String known = knownSerialno(d);
            if (known != null) return new Device(d.serial, d.state, d.model, d.product, d.codename, d.usb, known);
            if (!d.ready()) return d;
            try {
                String serialno = capture(adbArgs(d, "shell", "getprop", "ro.serialno"), 2).trim();
                if (serialno.contains(" ")) return d; // an error, not a serial
                return new Device(d.serial, d.state, d.model, d.product, d.codename, d.usb, serialno);
            } catch (Exception e) {
                return d;
            }
        })).toList();
        return withSerials.stream().map(CompletableFuture::join).toList();
    }

    // The devices to install on: --onto (a comma list, or all), then DECK_DEVICE, then the default,
    // then the only one connected.
    static List<Device> targets(String onto) throws Exception {
        String query = onto != null ? onto : firstSet(System.getenv("DECK_DEVICE"), System.getenv("DECK_SERIAL"));
        if (query == null) return List.of(target(null));
        List<Device> all = devices();
        if (query.equals("all")) {
            List<Device> ready = physical(all.stream().filter(Device::ready).toList());
            if (ready.isEmpty()) throw new Fail(noDevices(all));
            return ready;
        }
        Map<String, Device> chosen = new LinkedHashMap<>();
        for (String one : query.split(",")) {
            if (one.isBlank()) continue;
            Device d = match(all, one.trim());
            chosen.putIfAbsent(d.key(), d);
        }
        if (chosen.isEmpty()) throw new Fail("--onto needs a device");
        return List.copyOf(chosen.values());
    }

    // The one device to use: --onto, then DECK_DEVICE, then the default, then the only one connected.
    static Device target(String onto) throws Exception {
        List<Device> all = devices();
        String query = onto != null ? onto : firstSet(System.getenv("DECK_DEVICE"), System.getenv("DECK_SERIAL"));
        if (query != null) return match(all, query);

        Properties saved = loadDefault();
        String key = saved.getProperty("device.serialno");
        if (key != null) {
            Device d = preferUsb(all.stream().filter(x -> x.ready() && x.key().equals(key)).toList());
            if (d != null) return d;
            throw new Fail("the default device, " + saved.getProperty("device.name", key) + ", isn't connected.\n"
                    + "Connect it, or use --onto, or choose another with ./deck pick.\n\n" + table(all, null));
        }

        List<Device> ready = physical(all.stream().filter(Device::ready).toList());
        if (ready.size() == 1) return ready.get(0);
        if (ready.isEmpty()) throw new Fail(noDevices(all));
        if (!interactive()) {
            throw new Fail("several devices are connected. Choose one with ./deck pick, or use --onto.\n\n" + table(all, null));
        }
        System.out.println("Several devices are connected. The one you choose becomes the default (change it with ./deck pick).\n");
        return choose(all, null);
    }

    static void pick(String query) throws Exception {
        List<Device> all = devices();
        if (query != null) {
            saveDefault(match(all, query));
            return;
        }
        if (all.stream().noneMatch(Device::ready)) throw new Fail(noDevices(all));
        if (!interactive()) throw new Fail("not a terminal: name the device instead, as in ./deck pick rp5");
        Properties saved = loadDefault();
        choose(all, saved.getProperty("device.serialno"));
    }

    // Shows the numbered list and asks. A name works as well as a number.
    static Device choose(List<Device> all, String currentKey) throws Exception {
        List<Device> shown = physical(all.stream().filter(Device::ready).toList());
        System.out.println(table(shown, currentKey));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        while (true) {
            System.out.print(currentKey != null ? "Device (Enter keeps the default): " : "Device: ");
            System.out.flush();
            String answer = in.readLine();
            if (answer == null) throw new Fail("no device chosen");
            answer = answer.trim();
            if (answer.isEmpty()) {
                if (currentKey == null) continue;
                Device current = preferUsb(shown.stream().filter(d -> d.key().equals(currentKey)).toList());
                if (current != null) {
                    System.out.println("Kept the default: " + current.name());
                    return current;
                }
                System.out.println("Kept the default (it isn't connected now).");
                throw new Fail("no device chosen", 0);
            }
            Device chosen = null;
            try {
                int n = Integer.parseInt(answer);
                if (n >= 1 && n <= shown.size()) chosen = shown.get(n - 1);
            } catch (NumberFormatException notNumber) {
                try {
                    chosen = match(all, answer);
                } catch (Fail f) {
                    System.out.println(f.getMessage().lines().findFirst().orElse(""));
                    continue;
                }
            }
            if (chosen == null) { System.out.println("Type 1 to " + shown.size() + "."); continue; }
            saveDefault(chosen);
            return chosen;
        }
    }

    static void listDevices() throws Exception {
        List<Device> all = devices();
        if (all.isEmpty()) throw new Fail(noDevices(all));
        System.out.println(table(all, loadDefault().getProperty("device.serialno")));
    }

    static String table(List<Device> devices, String defaultKey) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"", "Device", "Names", "Link", "Serial", ""});
        int n = 0;
        for (Device d : devices) {
            String status = !d.ready() ? d.state : d.key().equals(defaultKey) ? "default" : "";
            rows.add(new String[] {d.ready() ? String.valueOf(++n) : "-", d.name(), String.join(", ", names(d, devices)),
                    d.link(), d.serial, status});
        }
        int[] width = new int[6];
        for (String[] r : rows) for (int i = 0; i < 6; i++) width[i] = Math.max(width[i], r[i].length());
        return rows.stream().map(r -> {
            StringBuilder line = new StringBuilder("  ");
            for (int i = 0; i < 6; i++) line.append(String.format("%-" + (width[i] + 2) + "s", r[i]));
            return line.toString().stripTrailing();
        }).collect(Collectors.joining("\n"));
    }

    static String noDevices(List<Device> all) {
        List<Device> waiting = all.stream().filter(d -> !d.ready()).toList();
        if (waiting.isEmpty()) {
            return "no devices in adb. Plug one in with USB debugging on, or connect one over Wi-Fi (adb connect HOST:PORT, or adb pair).";
        }
        return "no device is ready:\n" + table(all, null) + "\nunauthorized: accept the USB debugging prompt on the device. "
                + "no permissions: on Linux, add udev rules for it.";
    }

    // ---- Device matching ----

    // Lowercase letters and digits only: "Retroid_Pocket_5" and "retroid pocket 5" are the same.
    static String norm(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    // Initials of the model: Pixel_10_Pro gives p10p (numbers whole) and p1p; Retroid_Pocket_5 gives rp5.
    static List<String> initials(Device d) {
        String[] words = d.model.split("[_\\s-]+");
        if (words.length < 2) return List.of();
        StringBuilder whole = new StringBuilder(), first = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            whole.append(w.chars().allMatch(Character::isDigit) ? w : w.substring(0, 1));
            first.append(w.charAt(0));
        }
        return Stream.of(whole.toString(), first.toString()).map(Deck::norm).distinct().toList();
    }

    // 3: initials, a whole name or a serial; 2: the start of the model, device or product name;
    // 1: the start of a later word in the model, the start of the hardware serial, or 3+ letters inside the model.
    // Only the first match wins, so "a" picks ASUS_AI2302 over the Pixel whose adb name is adb-64250...
    static int score(Device d, String query) {
        String q = norm(query);
        if (q.isEmpty()) return 0;
        Set<String> exact = new LinkedHashSet<>(initials(d));
        for (String s : List.of(d.serial, d.serialno, d.model, d.codename, d.product)) if (!s.isEmpty()) exact.add(norm(s));
        if (exact.contains(q) || d.serial.equals(query)) return 3;
        for (String s : List.of(d.model, d.codename, d.product)) {
            if (!s.isEmpty() && norm(s).startsWith(q)) return 2;
        }
        for (String w : d.model.split("[_\\s-]+")) if (!w.isEmpty() && norm(w).startsWith(q)) return 1;
        if (!d.serialno.isEmpty() && norm(d.serialno).startsWith(q)) return 1;
        return q.length() >= 3 && norm(d.model).contains(q) ? 1 : 0;
    }

    static Device match(List<Device> all, String query) {
        int best = all.stream().mapToInt(d -> score(d, query)).max().orElse(0);
        if (best == 0) {
            throw new Fail("no device matches '" + query + "'." + (all.isEmpty() ? " No devices are connected." : "\n\n" + table(all, null)));
        }
        List<Device> hits = all.stream().filter(d -> score(d, query) == best).toList();
        List<Device> phones = physical(hits);
        if (phones.size() > 1) {
            throw new Fail("'" + query + "' matches " + phones.size() + " devices; use a longer name or the serial.\n\n" + table(hits, null));
        }
        Device d = preferUsb(hits.stream().filter(Device::ready).toList());
        if (d == null) throw new Fail(hits.get(0).name() + " isn't ready (" + hits.get(0).state + ").\n" + noDevices(hits));
        return d;
    }

    // Names that pick this device and no other connected one, shortest kinds first.
    static List<String> names(Device d, List<Device> all) {
        List<String> candidates = new ArrayList<>(initials(d).subList(0, Math.min(1, initials(d).size())));
        if (!d.codename.isEmpty()) candidates.add(d.codename.toLowerCase(Locale.ROOT));
        return candidates.stream().distinct().filter(name -> {
            Set<String> keys = all.stream().filter(x -> score(x, name) == 3).map(Device::key).collect(Collectors.toSet());
            return keys.size() == 1;
        }).toList();
    }

    // One entry per phone: a phone on both USB and Wi-Fi is listed once, by USB.
    static List<Device> physical(List<Device> devices) {
        Map<String, List<Device>> byKey = new LinkedHashMap<>();
        for (Device d : devices) byKey.computeIfAbsent(d.key(), k -> new ArrayList<>()).add(d);
        return byKey.values().stream().map(Deck::preferUsb).toList();
    }

    static Device preferUsb(List<Device> same) {
        return same.stream().min(Comparator.comparing(d -> !d.usb)).orElse(null);
    }

    // ---- The default device, kept in .deck.properties (not in git) ----

    // In the main checkout, so every git worktree of it shares one default.
    static Path defaultFile() { return mainCheckout().resolve(".deck.properties"); }

    // A worktree's .git is a file, "gitdir: <main>/.git/worktrees/<name>".
    static Path mainCheckout() {
        Path git = root.resolve(".git");
        try {
            if (Files.isRegularFile(git)) {
                String line = Files.readAllLines(git).stream().filter(l -> l.startsWith("gitdir:")).findFirst().orElse("");
                for (Path p = root.resolve(line.substring("gitdir:".length()).trim()).normalize(); p != null; p = p.getParent()) {
                    if (p.getFileName() != null && p.getFileName().toString().equals(".git")) return p.getParent();
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Not a worktree we understand: use this checkout.
        }
        return root;
    }

    static Properties loadDefault() throws IOException {
        Properties p = new Properties();
        if (Files.isRegularFile(defaultFile())) {
            try (Reader r = Files.newBufferedReader(defaultFile(), StandardCharsets.UTF_8)) { p.load(r); }
        }
        return p;
    }

    static void saveDefault(Device d) throws IOException {
        Properties p = loadDefault();
        p.setProperty("device.serialno", d.key());
        p.setProperty("device.name", d.name());
        if (!dryRun) {
            try (Writer w = Files.newBufferedWriter(defaultFile(), StandardCharsets.UTF_8)) {
                p.store(w, "The default device for ./deck. Change it with ./deck pick.");
            }
        }
        System.out.println("Default device: " + paint(GREEN, d.name()) + " " + paint(DIM, "(" + d.key() + ")"));
    }

    // ---- Agents taking turns on the deck (DeviceLock.java) ----

    // An agent waits for its turn before changing the device. Without an agent identity (you, in a
    // terminal), it just warns.
    static void takeDeviceLock(String note) throws Exception { takeDeviceLock(note, false); }

    // [tv]: the TV's lock, for DeckTV, instead of the deck's.
    static void takeDeviceLock(String note, boolean tv) throws Exception {
        if (dryRun) return;
        DeviceLock lock = new DeviceLock(tv);
        String owner = DeviceLock.owner();
        if (owner != null) {
            int wait = Bench.number(firstSet(System.getenv("DECK_LOCK_WAIT"), "540"));
            if (!lock.acquire(owner, wait, note)) throw new Fail(lock.device + " is busy; try again");
        } else {
            String status = lock.locked(lock::status);
            if (status.startsWith("held")) warn("note: an agent is testing on " + lock.device + " (" + status.lines().findFirst().orElse("") + ")");
        }
    }

    // ---- Running things ----

    static String adbPath;

    // adb from the Android SDK: ANDROID_HOME, ANDROID_SDK_ROOT, local.properties, the usual places, then PATH.
    static String adb() throws IOException {
        if (adbPath != null) return adbPath;
        List<String> sdks = new ArrayList<>();
        sdks.add(System.getenv("ANDROID_HOME"));
        sdks.add(System.getenv("ANDROID_SDK_ROOT"));
        Path local = root.resolve("local.properties");
        if (Files.isRegularFile(local)) {
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(local, StandardCharsets.UTF_8)) { p.load(r); }
            sdks.add(p.getProperty("sdk.dir"));
        }
        String home = System.getProperty("user.home");
        if (WINDOWS) sdks.add(System.getenv("LOCALAPPDATA") + "\\Android\\Sdk");
        else if (MAC) sdks.add(home + "/Library/Android/sdk");
        else sdks.add(home + "/Android/Sdk");
        String exe = WINDOWS ? "adb.exe" : "adb";
        for (String sdk : sdks) {
            if (sdk == null || sdk.isEmpty()) continue;
            Path p = Path.of(sdk, "platform-tools", exe);
            if (Files.isRegularFile(p)) return adbPath = p.toString();
        }
        return adbPath = "adb";
    }

    static List<String> adbArgs(Device d, String... args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of(adb(), "-s", d.serial));
        cmd.addAll(List.of(args));
        return cmd;
    }

    static String adbOutput(Device d, String... args) throws Exception { return capture(adbArgs(d, args)); }

    // ---- Android builds in RAM ----

    static final Path RAM_BUILDS = Path.of("/tmp/deck-builds-" + System.getProperty("user.name")); // one folder per checkout
    static final int RAM_TO_START = 16, RAM_TO_CONTINUE = 6; // GB available: Gradle needs about 8 of it

    static Path ramFolder() {
        return RAM_BUILDS.resolve(root.getFileName() + "-" + Integer.toHexString(root.toString().hashCode()));
    }

    // This checkout's builds in RAM, or null if they're in the usual build/ folders.
    static Path ramBuilds() throws IOException {
        return Files.isRegularFile(ramFolder().resolve("checkout")) && isOurs(RAM_BUILDS) ? ramFolder() : null;
    }

    // Anyone can make a folder in /tmp.
    static boolean isOurs(Path dir) throws IOException {
        return Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)
                && Files.getOwner(dir, LinkOption.NOFOLLOW_LINKS).getName().equals(System.getProperty("user.name"));
    }

    // Before a build: makes this checkout's folder in RAM if there's room, else removes it.
    // Also removes the builds of deleted checkouts.
    static void startRamBuilds() throws IOException {
        if (dryRun || WINDOWS || MAC) return;
        if ("disk".equals(System.getenv("DECK_BUILD"))) { deleteTree(ramFolder()); return; }
        Path tmp = RAM_BUILDS.getParent();
        if (!Files.getFileStore(tmp).type().equals("tmpfs")) return;
        try {
            Files.createDirectory(RAM_BUILDS, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } catch (FileAlreadyExistsException e) {
            if (!isOurs(RAM_BUILDS)) return;
        }
        try (Stream<Path> folders = Files.list(RAM_BUILDS)) {
            for (Path folder : folders.toList()) {
                Path checkout = folder.resolve("checkout");
                if (Files.isRegularFile(checkout) && !Files.exists(Path.of(Files.readString(checkout), "deck"))) deleteTree(folder);
            }
        } catch (IOException | UncheckedIOException ignored) {
            // Another ./deck is removing the same one.
        }
        Path mine = ramFolder();
        long available = Files.getFileStore(tmp).getUsableSpace();
        for (String line : Files.readAllLines(Path.of("/proc/meminfo"))) {
            if (line.startsWith("MemAvailable:")) available = Math.min(available, Long.parseLong(line.replaceAll("\\D", "")) << 10);
        }
        if (available >> 30 < (Files.exists(mine) ? RAM_TO_CONTINUE : RAM_TO_START)) {
            step("RAM is low, so this builds on the disk");
            deleteTree(mine);
            return;
        }
        Files.createDirectories(mine);
        Files.writeString(mine.resolve("checkout"), root.toString());
    }

    // A path to show: relative to the checkout if it's in it.
    static String shown(Path p) { return (p.startsWith(root) ? root.relativize(p) : p).toString(); }

    static void gradle(String... tasks) throws Exception {
        List<String> cmd = new ArrayList<>(WINDOWS
                ? List.of("cmd.exe", "/c", root.resolve("gradlew.bat").toString())
                : List.of(root.resolve("gradlew").toString()));
        cmd.addAll(List.of(tasks));
        if (ramBuilds() != null) cmd.add("-Pdeck.buildRoot=" + ramBuilds());
        exec(cmd);
    }

    // Runs a command in the terminal; with --dry-run, only shows it.
    static void exec(List<String> cmd) throws Exception {
        if (dryRun) { System.out.println("+ " + show(cmd)); return; }
        int code;
        try {
            code = new ProcessBuilder(cmd).directory(root.toFile()).inheritIO().start().waitFor();
        } catch (IOException e) {
            throw notFound(cmd, e);
        }
        if (code != 0) throw new Fail(show(cmd.subList(0, Math.min(cmd.size(), 4))) + "... failed (exit " + code + ")", code);
    }

    record Result(int code, String out) {}

    // Runs a command that changes something, printing its output as it comes and keeping it for errors.
    // With --dry-run, only shows it.
    static Result execShowing(List<String> cmd) throws Exception {
        if (dryRun) { System.out.println("+ " + show(cmd)); return new Result(0, ""); }
        Process p;
        try {
            p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true)
                    .redirectInput(ProcessBuilder.Redirect.from(nullFile())).start();
        } catch (IOException e) {
            throw notFound(cmd, e);
        }
        StringBuilder out = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                System.out.println(paint(DIM, line));
                out.append(line).append('\n');
            }
        }
        return new Result(p.waitFor(), out.toString());
    }

    // Runs a command and returns what it printed. Reads happen even in a dry run.
    static String capture(List<String> cmd) throws Exception { return capture(cmd, 0); }

    static byte[] captureBytes(List<String> cmd) throws Exception {
        Process p;
        try {
            p = new ProcessBuilder(cmd).directory(root.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectInput(ProcessBuilder.Redirect.from(nullFile())).start();
        } catch (IOException e) {
            throw notFound(cmd, e);
        }
        byte[] out = p.getInputStream().readAllBytes();
        p.waitFor();
        return out;
    }

    // With a timeout in seconds, a command that takes longer is stopped and gives "".
    static String capture(List<String> cmd, int timeout) throws Exception {
        Process p;
        try {
            p = new ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true)
                    .redirectInput(ProcessBuilder.Redirect.from(nullFile())).start();
        } catch (IOException e) {
            throw notFound(cmd, e);
        }
        CompletableFuture<String> out = CompletableFuture.supplyAsync(() -> {
            try {
                return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "";
            }
        });
        if (timeout > 0 && !p.waitFor(timeout, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return "";
        }
        p.waitFor();
        return out.join();
    }

    static Fail notFound(List<String> cmd, IOException e) {
        if (cmd.get(0).equals("adb")) {
            return new Fail("adb not found. Install the Android SDK platform-tools, or set ANDROID_HOME to your SDK.");
        }
        return new Fail("couldn't run " + cmd.get(0) + ": " + e.getMessage());
    }

    static String show(List<String> cmd) {
        return cmd.stream().map(a -> a.isEmpty() || a.matches(".*[\\s\"'].*") ? '"' + a + '"' : a)
                .map(a -> a.startsWith(root.toString()) ? root.relativize(Path.of(a)).toString() : a)
                .collect(Collectors.joining(" "));
    }

    // ---- Helpers ----

    static final class Fail extends RuntimeException {
        final int code;

        Fail(String message) { this(message, 1); }

        Fail(String message, int code) { super(message); this.code = code; }
    }

    static Path findRoot() {
        String given = System.getProperty("deck.root");
        Path dir = (given != null ? Path.of(given) : Path.of("")).toAbsolutePath();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("settings.gradle.kts")) && Files.isDirectory(p.resolve("app"))) return p;
        }
        throw new Fail("run this inside the Deck repository");
    }

    // Asking only makes sense in a terminal. Java 22+ has a Console even when piped, so ask it.
    static boolean interactive() {
        java.io.Console console = System.console();
        if (console == null) return false;
        try {
            return (Boolean) java.io.Console.class.getMethod("isTerminal").invoke(console);
        } catch (ReflectiveOperationException olderJava) {
            return true;
        }
    }

    static boolean onPath(String program) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String dir : path.split(java.io.File.pathSeparator)) {
            if (Files.isExecutable(Path.of(dir, program))) return true;
        }
        return false;
    }

    static java.io.File nullFile() { return new java.io.File(WINDOWS ? "NUL" : "/dev/null"); }

    static String firstSet(String... values) {
        for (String v : values) if (v != null && !v.isEmpty()) return v;
        return null;
    }

    static String capitalize(String s) { return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1); }

    static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> paths = Files.walk(from)) {
            for (Path p : (Iterable<Path>) paths::iterator) {
                Path target = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(target);
                else Files.copy(p, target, StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
