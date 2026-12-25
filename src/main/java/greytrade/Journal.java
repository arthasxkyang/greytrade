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

    static String digest(byte[] bytes) {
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

    void requireSpace(String row, int outstanding) {
        if (!fits(data.length,row.getBytes(UTF_8).length+1,outstanding))
            throw new IllegalArgumentException("账本容量不足，请联系管理员");
    }

    void append(String row, int outstanding) throws IOException {
        synchronized (Journal.class) {
            appendLocked(row,outstanding);
        }
    }

    // resolve 含五个最长十进制字段及两组四项余额，按 UTF-8 最多 512 字节预留。
    static boolean fits(int used, int extra, int outstanding) {
        return outstanding>=0 && used+(long)extra+512L*outstanding<=LIMIT;
    }

    private void appendLocked(String row, int outstanding) throws IOException {
        verify();
        byte[] extra = (row + "\n").getBytes(UTF_8);
        check(fits(data.length,extra.length,outstanding));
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

    // 每次换价的首单携带完整快照。回滚、导出和修复仍使用同一套双日志与提交摘要。
    static SupplyPrices prices(String row, BundledCatalog base) throws IOException {
        var fields = row.split("\t",-1);
        check(fields.length==17 && fields[3].equals("supply"));
        var wire = new String(Base64.getDecoder().decode(fields[10]), UTF_8);
        return SupplyPrices.parse(wire,base);
    }

    static String encode(Receipt r, SupplyPrices firstUse) {
        var o = r.order();
        String action = switch (o.action()) {
            case Reserve(Box b, boolean witnessed) -> String.join("\t", witnessed ? "opened" : "reserve", b.dimension(), join(b.ids()), join(b.positions()),
                    b.source().table(), b.source().structure(), "" + b.roll());
            case Confirm(UUID ref) -> "confirm\t" + ref;
            case FindTransfer t -> String.join("\t", t.grant() ? "grant" : "salvage", t.before(), t.after());
            case Finish(Outcome outcome) -> "finish\t" + outcome.name();
            case Deliver() -> "deliver";
            case Dispatch d -> String.join("\t","dispatch",d.dimension(),""+d.x(),""+d.y(),""+d.z(),
                    ""+d.start(),""+d.duration(),d.style());
            case Land l -> "land\t"+l.flightId()+"\t"+l.actualY()+"\t"+l.touchdownTick();
            case Recall recall -> "recall\t"+recall.flightId()+"\t"+recall.now();
            case Collect c -> String.join("\t","collect",c.flightId().toString(),c.before(),c.after());
            case Pickup p -> String.join("\t","pickup",p.owner().toString(),p.flightId().toString(),
                    ""+p.now(),p.before(),p.after());
            case Expire e -> "expire\t"+e.flightId()+"\t"+e.now();
            case Market.Trade t -> t.intent().price()==Market.PRICE
                    ? String.join("\t","trade",""+t.intent().price(),t.intent().key(),
                            ""+t.intent().quantity(),t.before(),t.after())
                    : String.join("\t","supply",""+t.intent().price(),t.intent().key(),
                            ""+t.intent().quantity(),t.before(),t.after(),t.intent().payment(),
                            firstUse==null ? "-" : Base64.getEncoder().encodeToString(firstUse.wire().getBytes(UTF_8)));
            case Market.Resolve(UUID ref, Market.Result result) -> "resolve\t"+ref+"\t"+result;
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
            case "grant", "salvage" -> new FindTransfer(f[3].equals("grant"),f[4],f[5]);
            case "finish" -> new Finish(Outcome.valueOf(f[4]));
            case "deliver" -> new Deliver();
            case "dispatch" -> new Dispatch(f[4],Integer.parseInt(f[5]),Integer.parseInt(f[6]),Integer.parseInt(f[7]),
                    Long.parseLong(f[8]),Integer.parseInt(f[9]),f[10]);
            case "land" -> new Land(UUID.fromString(f[4]),Double.parseDouble(f[5]),Long.parseLong(f[6]));
            case "recall" -> new Recall(UUID.fromString(f[4]),Long.parseLong(f[5]));
            case "collect" -> new Collect(UUID.fromString(f[4]),f[5],f[6]);
            case "pickup" -> new Pickup(UUID.fromString(f[4]),UUID.fromString(f[5]),Long.parseLong(f[6]),f[7],f[8]);
            case "expire" -> new Expire(UUID.fromString(f[4]),Long.parseLong(f[5]));
            case "trade" -> new Market.Trade(new Market.Intent(Long.parseLong(f[4]),f[5],Integer.parseInt(f[6])),f[7],f[8]);
            case "supply" -> new Market.Trade(new Market.Intent(Long.parseLong(f[4]),f[5],Integer.parseInt(f[6]),f[9]),f[7],f[8]);
            case "resolve" -> new Market.Resolve(UUID.fromString(f[4]),Market.Result.valueOf(f[5]));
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
