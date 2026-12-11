// ./deck release: what changed since each app's last release, and tagging a new one.
//
// Each app is released from its own git tag: deck-v1.2.0 (Deck and the desktop app), keyboard-v1.2.0
// and tv-v1.2.0. Pushing the tag starts .github/workflows/release.yml, which builds it and leaves a
// draft release on GitHub to write notes for and publish.

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Release {
    // What each release is built from: a change under any of these paths is a change to it.
    enum Product {
        DECK("deck", "Deck", "Deck and the desktop app", List.of("app", "desktop", "shared")),
        KEYBOARD("keyboard", "Deck Keyboard", "Deck Keyboard", List.of("keyboard", "shared")),
        TV("tv", "DeckTV", "DeckTV", List.of("tv", "shared"));

        // name: the release's title, as the workflow names it. title: what the release holds.
        final String id, name, title;
        final List<String> paths;

        Product(String id, String name, String title, List<String> paths) {
            this.id = id; this.name = name; this.title = title; this.paths = paths;
        }

        String tag(String version) { return id + "-v" + version; }

        static Product of(String s) {
            if (s.equals("desktop")) throw new Deck.Fail("the desktop app is released with Deck: ./deck release deck VERSION");
            for (Product p : values()) if (p.id.equals(s)) return p;
            throw new Deck.Fail("unknown app '" + s + "': use deck, keyboard or tv");
        }
    }

    static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?");

    static void command(List<String> args, Deck.Options o) throws Exception {
        if (args.isEmpty()) { status(); return; }
        if (args.size() != 2) throw new Deck.Fail("usage: ./deck release [deck|keyboard|tv VERSION]");
        release(Product.of(args.get(0)), args.get(1).replaceFirst("^v", ""), o);
    }

    // Each app's last release and the commits since, newest first.
    static void status() throws Exception {
        for (Product p : Product.values()) {
            String last = lastTag(p);
            List<String> commits = commitsSince(p, last);
            String since = last == null ? Deck.paint(Deck.DIM, "not released yet")
                    : commits.isEmpty() ? Deck.paint(Deck.DIM, last + ", nothing changed since")
                    : last + ", " + Deck.paint(Deck.YELLOW, commits.size() + (commits.size() == 1 ? " change" : " changes") + " since");
            System.out.println(Deck.app(p.title) + "  " + since);
            if (last == null) continue;
            int shown = Math.min(commits.size(), 10);
            for (String c : commits.subList(0, shown)) System.out.println("  " + c);
            if (commits.size() > shown) System.out.println(Deck.paint(Deck.DIM, "  and " + (commits.size() - shown) + " more"));
        }
        System.out.println();
        System.out.println(Deck.paint(Deck.DIM, "Release one with ./deck release deck|keyboard|tv VERSION"));
    }

    static void release(Product p, String version, Deck.Options o) throws Exception {
        if (!VERSION.matcher(version).matches()) throw new Deck.Fail("'" + version + "' isn't a version like 1.2.0 or 1.2.0-beta.1");
        String tag = p.tag(version);
        if (!git("tag", "--list", tag).isEmpty()) throw new Deck.Fail(tag + " already exists");
        String last = lastTag(p);
        if (last != null && compare(version, last.substring(p.id.length() + 2)) <= 0) {
            throw new Deck.Fail(version + " isn't newer than the last release, " + last);
        }

        // The release builds what's on GitHub, so the commit must be pushed to main first.
        Deck.step("Checking that this commit is on GitHub's main");
        if (!Deck.dryRun) Deck.exec(List.of("git", "fetch", "--quiet", "origin", "main"));
        String head = git("rev-parse", "--short", "HEAD");
        if (gitCode("merge-base", "--is-ancestor", "HEAD", "origin/main") != 0) {
            throw new Deck.Fail("this commit (" + head + ") isn't on origin/main: push it first");
        }
        if (!git("status", "--porcelain", "--untracked-files=no").isEmpty()) {
            Deck.warn("you have uncommitted changes; they won't be in the release");
        }

        List<String> commits = commitsSince(p, last);
        System.out.println(Deck.app(p.title) + " " + version + " from " + head + " " + git("log", "-1", "--format=%s")
                + Deck.paint(Deck.DIM, last == null ? " (the first release)" : " (" + commits.size() + " changes since " + last + ")"));
        Deck.confirm(o, "Tag " + tag + " and push it, which builds the release on GitHub?");
        Deck.exec(List.of("git", "tag", "--annotate", tag, "--message", p.name + " " + version));
        Deck.exec(List.of("git", "push", "origin", tag));
        if (Deck.dryRun) return;

        String repo = repoUrl();
        System.out.println("Pushed " + tag + ". GitHub is building it" + (repo != null ? ": " + repo + "/actions" : "") + ".");
        System.out.println("When it's done, write the notes on its draft release and publish it"
                + (repo != null ? ": " + repo + "/releases" : "") + ".");
    }

    // The product's newest tag that this commit includes, or null.
    static String lastTag(Product p) throws Exception {
        String t = git("describe", "--tags", "--abbrev=0", "--match", p.id + "-v*", "HEAD");
        return t.isEmpty() ? null : t;
    }

    static List<String> commitsSince(Product p, String tag) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git", "log", "--format=%h %s", tag == null ? "HEAD" : tag + "..HEAD", "--"));
        cmd.addAll(p.paths);
        String out = new String(Deck.captureBytes(cmd), StandardCharsets.UTF_8).trim();
        return out.isEmpty() ? List.of() : out.lines().toList();
    }

    // https://github.com/owner/repo from the origin remote, or null when it isn't on GitHub.
    static String repoUrl() throws Exception {
        Matcher m = Pattern.compile("github\\.com[:/]([^/]+/[^/]+?)(\\.git)?/?$").matcher(git("remote", "get-url", "origin"));
        return m.find() ? "https://github.com/" + m.group(1) : null;
    }

    // 1.2.0-beta.1 < 1.2.0 < 1.2.1. Suffixes compare as text.
    static int compare(String a, String b) {
        Matcher x = VERSION.matcher(a), y = VERSION.matcher(b);
        if (!x.matches() || !y.matches()) return a.compareTo(b);
        for (int i = 1; i <= 3; i++) {
            int c = Integer.compare(Integer.parseInt(x.group(i)), Integer.parseInt(y.group(i)));
            if (c != 0) return c;
        }
        String s = x.group(4), t = y.group(4);
        if (s == null || t == null) return s == null ? (t == null ? 0 : 1) : -1;
        return s.compareTo(t);
    }

    // git's output (stderr dropped), trimmed.
    static String git(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        return new String(Deck.captureBytes(cmd), StandardCharsets.UTF_8).trim();
    }

    static int gitCode(String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        return new ProcessBuilder(cmd).directory(Deck.root.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
    }
}
