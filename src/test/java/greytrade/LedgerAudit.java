package greytrade;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;

/** 直接构造磁盘异常，不调用生产编码器生成校验值。 */
public final class LedgerAudit {
    public static void main(String[] args) throws Exception {
        var catalog = BundledCatalog.load().loot();
        Path root = Files.createDirectory(Path.of("audit"));
        Path dir = Files.createDirectory(root.resolve("greytrade"));
        String raw = Files.readString(Path.of("smoke/greytrade/orders.tsv"));
        for (String invalid : List.of(raw.replace("GT1", "GT0"), raw + raw.lines().skip(1).findFirst().orElseThrow() + "\n",
                raw.replace("\t0.4\t", "\t0.3\t"), raw.replace("\t999999\t", "\t1000000\t"),
                raw.substring(0, raw.length() - 2) + "9\n", raw.replace("\t2\tfinish", "\t0\tfinish"))) {
            assert !raw.equals(invalid);
            var path = Files.writeString(dir.resolve("orders.tsv"), invalid);
            Files.writeString(dir.resolve("backup.tsv"), invalid);
            var hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
            Files.writeString(root.resolve("greytrade.head"), HexFormat.of().formatHex(hash));
            try {
                new WorldLedger(root, catalog);
                throw new AssertionError("异常记录通过校验");
            } catch (IllegalArgumentException expected) {
                assert invalid.equals(Files.readString(path));
            }
        }
        Path clean = Files.createDirectory(Path.of("late"));
        var ledger = new WorldLedger(clean, catalog);
        UUID player = UUID.randomUUID();
        UUID request = UUID.randomUUID();
        var box = new Box(DIMENSION, Set.of(UUID.randomUUID()), Set.of(5L),
                catalog.rules().keySet().iterator().next(), 500000);
        Find item = ledger.submit(new Order(player, request, 0, new Reserve(box))).award();
        ledger.submit(new Order(player, UUID.randomUUID(), 1, new Finish(Outcome.DIED)));
        ledger = new WorldLedger(clean, catalog);
        ledger.submit(new Order(player, UUID.randomUUID(), 2, new Confirm(request)));
        assert ledger.state(player).pouch().pending().isEmpty();
        assert ledger.state(player).pouch().settled().get(item) == 1;
        assert ledger.state(player).account().credits() == 0;
        var second = new Box(DIMENSION, Set.of(UUID.randomUUID()), Set.of(6L), box.source(), 0);
        var third = new Box(DIMENSION, Set.of(UUID.randomUUID()), Set.of(7L), box.source(), 42);
        var witnessed = UUID.randomUUID();
        ledger.submit(new Order(player, witnessed, 3, new Reserve(second, true)));
        ledger.submit(new Order(player, UUID.randomUUID(), 4, new Reserve(third)));
        for (int i = 0; i < 2; i++) {
            ledger = new WorldLedger(clean, catalog);
            ledger.recoverOpenings();
            assert ledger.pending().size() == 1 && !ledger.pending().containsKey(new Ticket(player, witnessed));
            assert ledger.state(player).account().revision() == 6;
            assert ledger.state(player).pouch().pending().values().stream().mapToLong(Long::longValue).sum() == 1;
            assert !ledger.available(player, second) && !ledger.available(player, third);
        }
        System.out.println("独立磁盘复核通过，拒绝六种摘要匹配的异常，阵亡后跨重启补确认保留全价");
    }
}
