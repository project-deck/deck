// Agents take turns on the deck (the test device) with this lock: ./deck lock acquire|release|status.
// The TV (DeckTV's test device) has a lock of its own: ./deck lock ... --tv.
//
// You are identified by $DECK_LOCK_OWNER, else $T3CODE_THREAD_ID, else $CLAUDE_CODE_SESSION_ID.
// A hold expires DECK_LOCK_TTL seconds (default 20 min) after the last acquire, so a crashed agent
// can't keep the device. A waiter keeps its place in the queue for 60 s after its last attempt.
//
// State, in DECK_LOCK_DIR (default: $XDG_RUNTIME_DIR or the temp dir, then deck-device-lock, or
// decktv-device-lock for the TV; DECK_LOCK_DIR gets -tv added for the TV):
//   holder        owner, acquired, renewed, note (tab separated, seconds since 1970)
//   queue/<t>.<owner>  one ticket per waiter; t orders them, the file's time keeps it alive
//   mutex         locked while the state changes, so two agents never change it at once

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

final class DeviceLock {
    static final int QUEUE_TTL = 60;

    final Path dir, holder, queue;
    final long ttl;
    /** The device it's for, in messages: "the deck" or "the TV". */
    final String device;

    DeviceLock(boolean tv) throws IOException {
        String base = Deck.firstSet(System.getenv("XDG_RUNTIME_DIR"), System.getProperty("java.io.tmpdir"));
        String given = System.getenv("DECK_LOCK_DIR");
        device = tv ? "the TV" : "the deck";
        dir = given != null && !given.isEmpty() ? Path.of(given + (tv ? "-tv" : ""))
                : Path.of(base, tv ? "decktv-device-lock" : "deck-device-lock");
        holder = dir.resolve("holder");
        queue = dir.resolve("queue");
        ttl = Long.parseLong(Deck.firstSet(System.getenv("DECK_LOCK_TTL"), "1200"));
        Files.createDirectories(queue);
    }

    // Who's asking: an agent's identity, or null for a person at a terminal.
    static String owner() {
        String who = Deck.firstSet(System.getenv("DECK_LOCK_OWNER"), System.getenv("T3CODE_THREAD_ID"),
                System.getenv("CLAUDE_CODE_SESSION_ID"));
        return who == null ? null : who.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    // ./deck lock <acquire|release|status>
    static void command(String action, Deck.Options o) throws Exception {
        DeviceLock lock = new DeviceLock(o.tv);
        switch (action == null ? "status" : action) {
            case "status" -> System.out.print(lock.locked(lock::status));
            case "acquire" -> {
                String who = owner();
                if (who == null) throw new Deck.Fail("no owner: set DECK_LOCK_OWNER to a name of your own", 2);
                if (!lock.acquire(who, o.lockWait, o.note)) throw new Deck.Fail("", 1); // acquire said why
            }
            case "release" -> {
                String who = owner();
                if (who == null && !o.force) throw new Deck.Fail("no owner: set DECK_LOCK_OWNER", 2);
                lock.locked(() -> { lock.release(who, o.force); return null; });
            }
            default -> throw new Deck.Fail("unknown lock command '" + action + "' (acquire, release, status)", 2);
        }
    }

    // Waits up to `wait` seconds in the queue for the device. With 0, tries once without queueing.
    boolean acquire(String who, int wait, String note) throws Exception {
        long deadline = now() + wait;
        boolean queued = wait > 0;
        while (true) {
            if (locked(() -> tryTake(who, note == null ? "" : note, queued))) {
                System.out.println("device-lock: " + device + " is yours (" + who + ")");
                return true;
            }
            if (now() >= deadline) {
                System.err.println("device-lock: busy, " + locked(this::status).lines().findFirst().orElse(""));
                if (queued) {
                    System.err.println("device-lock: you keep your place in the queue for " + QUEUE_TTL + "s; run acquire --wait again");
                }
                return false;
            }
            Thread.sleep(5000);
        }
    }

    record Holder(String owner, long since, long renewed, String note) {}

    Holder readHolder() throws IOException {
        if (!Files.isRegularFile(holder)) return null;
        String[] f = Files.readString(holder, StandardCharsets.UTF_8).stripTrailing().split("\t", -1);
        if (f.length < 3 || f[0].isEmpty()) return null;
        Holder h;
        try {
            h = new Holder(f[0], Long.parseLong(f[1]), Long.parseLong(f[2]), f.length > 3 ? f[3] : "");
        } catch (NumberFormatException e) {
            return null;
        }
        if (h.renewed + ttl < now()) {
            System.err.println("device-lock: " + h.owner + "'s hold expired (last renewed " + ago(h.renewed) + " ago)");
            Files.deleteIfExists(holder);
            return null;
        }
        return h;
    }

    void writeHolder(String who, long since, String note) throws IOException {
        Files.writeString(holder, who + "\t" + since + "\t" + now() + "\t" + note + "\n", StandardCharsets.UTF_8);
    }

    List<Path> tickets() throws IOException {
        try (Stream<Path> s = Files.list(queue)) {
            return s.sorted().toList();
        }
    }

    void pruneQueue() throws IOException {
        long cutoff = System.currentTimeMillis() - QUEUE_TTL * 1000L;
        for (Path t : tickets()) {
            try {
                if (Files.getLastModifiedTime(t).toMillis() < cutoff) Files.deleteIfExists(t);
            } catch (IOException gone) {
                // Another agent removed it.
            }
        }
    }

    Optional<Path> ticketOf(String who) throws IOException {
        return tickets().stream().filter(t -> t.getFileName().toString().endsWith("." + who)).findFirst();
    }

    // Takes the device if it's free and nobody is ahead in the queue; renews it if it's already yours.
    boolean tryTake(String who, String note, boolean joinQueue) throws IOException {
        Holder h = readHolder();
        pruneQueue();
        if (h != null && h.owner.equals(who)) {
            writeHolder(who, h.since, note.isEmpty() ? h.note : note);
            return true;
        }
        Path mine = ticketOf(who).orElse(null);
        if (joinQueue) {
            if (mine != null) {
                Files.setLastModifiedTime(mine, FileTime.fromMillis(System.currentTimeMillis()));
            } else {
                // Nanoseconds since 1970, 19 digits, so tickets sort by time as plain names.
                long t = System.currentTimeMillis() * 1_000_000L + System.nanoTime() % 1_000_000L;
                mine = queue.resolve(String.format("%019d.%s", t, who));
                Files.createFile(mine);
            }
        }
        if (h != null) return false;
        List<Path> waiting = tickets();
        if (!waiting.isEmpty() && !waiting.get(0).equals(mine)) return false;
        writeHolder(who, now(), note);
        if (mine != null) Files.deleteIfExists(mine);
        return true;
    }

    String status() throws IOException {
        Holder h = readHolder();
        pruneQueue();
        StringBuilder out = new StringBuilder();
        if (h != null) {
            long left = (h.renewed + ttl - now() + 59) / 60;
            out.append("held by ").append(h.owner).append(" for ").append(ago(h.since))
                    .append(h.note.isEmpty() ? "" : " (" + h.note + ")")
                    .append(", expires in ").append(left).append("min unless renewed\n");
        } else {
            out.append("free\n");
        }
        for (Path t : tickets()) {
            String name = t.getFileName().toString();
            out.append("waiting: ").append(name.substring(name.indexOf('.') + 1)).append('\n');
        }
        return out.toString();
    }

    void release(String who, boolean force) throws IOException {
        Holder h = readHolder();
        if (who != null) {
            for (Path t : tickets()) if (t.getFileName().toString().endsWith("." + who)) Files.deleteIfExists(t);
        }
        if (h == null) {
            System.out.println("device-lock: not held");
            return;
        }
        if (!h.owner.equals(who) && !force) {
            throw new Deck.Fail("held by " + h.owner + ", not you (--force clears it)", 1);
        }
        Files.deleteIfExists(holder);
        System.out.println("device-lock: released");
    }

    // Runs `body` while holding the mutex, waiting up to 10 s for it.
    <T> T locked(Callable<T> body) throws Exception {
        try (RandomAccessFile file = new RandomAccessFile(dir.resolve("mutex").toFile(), "rw");
             FileChannel channel = file.getChannel()) {
            FileLock lock = null;
            for (int i = 0; i < 100 && lock == null; i++) {
                lock = channel.tryLock();
                if (lock == null) Thread.sleep(100);
            }
            if (lock == null) throw new Deck.Fail("device-lock: state is busy", 2);
            try {
                return body.call();
            } finally {
                lock.release();
            }
        }
    }

    static long now() { return System.currentTimeMillis() / 1000; }

    static String ago(long since) {
        long s = now() - since;
        return s < 120 ? s + "s" : s / 60 + "min";
    }
}
