package greytrade;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.stream.Collectors;
import static java.nio.charset.StandardCharsets.UTF_8;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;

/** 两份只增日志，世界根的独立摘要文件为提交点。 */
final class Journal {
    final UUID id;
    private final Path primary, backup, head;
    private byte[] data;
    private String seal;

    Journal(Path world) throws IOException {
        Path dir = world.resolve("greytrade");
        primary = dir.resolve("orders.tsv");
        backup = dir.resolve("backup.tsv");
        head = world.resolve("greytrade.head");
        for (Path path : List.of(primary, backup, head))
            check(Files.notExists(path.resolveSibling(path.getFileName() + ".tmp")));
        if (Files.notExists(dir) && Files.notExists(head)) {
            Files.createDirectory(dir);
            write(("GT1\t" + UUID.randomUUID() + "\n").getBytes(UTF_8));
        }
        check(Files.size(head) == 64);
        seal = Files.readString(head);
        check(Files.size(primary) <= LIMIT);
        data = Files.readAllBytes(primary);
        verify();
        var header = new String(data, UTF_8).lines().findFirst().orElseThrow();
        id = UUID.fromString(header.substring(4));
        check(header.equals("GT1\t" + id));
        String raw = new String(data, UTF_8);
        check(raw.endsWith("\n") && !raw.contains("\r") && Arrays.equals(data, raw.getBytes(UTF_8)));
    }

    private static final int LIMIT = 64 * 1024 * 1024;

    Iterable<String> rows() {
        return () -> new String(data, UTF_8).lines().skip(1).iterator();
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    void verify() throws IOException {
        check(Files.size(head) == 64 && Files.readString(head).equals(seal) && digest(data).equals(seal));
        for (Path path : List.of(primary, backup))
            check(Files.size(path) == data.length && Arrays.equals(data, Files.readAllBytes(path)));
    }

    void append(String row) throws IOException {
        synchronized (Journal.class) {
            appendLocked(row);
        }
    }

    private void appendLocked(String row) throws IOException {
        verify();
        byte[] extra = (row + "\n").getBytes(UTF_8);
        check(extra.length <= LIMIT - data.length);
        byte[] next = Arrays.copyOf(data, data.length + extra.length);
        System.arraycopy(extra, 0, next, data.length, extra.length);
        write(next);
    }

    private void write(byte[] bytes) throws IOException {
        String next = digest(bytes);
        replace(primary, bytes);
        replace(backup, bytes);
        replace(head, next.getBytes(UTF_8));
        data = bytes;
        seal = next;
        verify();
    }

    private static void replace(Path path, byte[] bytes) throws IOException {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try (var channel = FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            var buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String join(Set<?> values) {
        return values.stream().map(Object::toString).sorted().collect(Collectors.joining(","));
    }

    private static String item(Find f) {
        return f == null ? "-" : String.join(",", f.id(), f.version(), "" + f.credits(), f.color());
    }

    private static String balance(TradeRules.Account a) {
        var m = a.memory();
        return a.credits() + "," + m.purple() + "," + m.gold() + "," + m.red();
    }

    static String encode(Receipt r) {
        var o = r.order();
        String action = switch (o.action()) {
            case Reserve(Box b, boolean witnessed) -> String.join("\t", witnessed ? "opened" : "reserve", b.dimension(), join(b.ids()), join(b.positions()),
                    b.source().table(), b.source().structure(), "" + b.roll());
            case Confirm(UUID ref) -> "confirm\t" + ref;
            case Finish(Outcome outcome) -> "finish\t" + outcome.name();
            case Sell(Optional<Find> one) -> "sell\t" + item(one.orElse(null));
        };
        return String.join("\t", o.player().toString(), o.request().toString(), "" + o.revision(), action,
                TradeRules.VERSION, LOOT_VERSION, "" + r.trip(), item(r.award()), balance(r.before()), balance(r.after()));
    }

    static Order parse(String row) {
        String[] f = row.split("\t", -1);
        Action action = switch (f[3]) {
            case "opened", "reserve" -> new Reserve(new Box(f[4],
                    Arrays.stream(f[5].split(",")).map(UUID::fromString).collect(Collectors.toSet()),
                    Arrays.stream(f[6].split(",")).map(Long::valueOf).collect(Collectors.toSet()),
                    new Source(f[7], f[8]), Integer.parseInt(f[9])), f[3].equals("opened"));
            case "confirm" -> new Confirm(UUID.fromString(f[4]));
            case "finish" -> new Finish(Outcome.valueOf(f[4]));
            case "sell" -> {
                String[] v = f[4].split(",");
                yield new Sell(f[4].equals("-") ? Optional.empty()
                        : Optional.of(new Find(v[0], v[1], Integer.parseInt(v[2]), v[3])));
            }
            default -> throw new IllegalArgumentException("未知操作");
        };
        return new Order(UUID.fromString(f[0]), UUID.fromString(f[1]), Long.parseLong(f[2]), action);
    }
}
