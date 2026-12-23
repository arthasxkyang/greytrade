package greytrade;

import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static greytrade.BundledCatalog.Kind.*;
import static greytrade.FindRules.Outcome;

/** 只读入口。目录损坏时禁用本模组功能，仍允许原世界启动。 */
@Mod("greytrade")
public final class GreyTrade {
    public GreyTrade() {
        try {
            var catalog = BundledCatalog.load();
            NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> register(event, catalog));
            LogUtils.getLogger().info("归航贸易已加载目录 {}", TradeRules.VERSION);
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().error("归航贸易目录加载失败，功能已停用", error);
        }
    }

    private static void register(RegisterCommandsEvent event, BundledCatalog catalog) {
        var root = Commands.literal("greytrade").requires(source -> source.hasPermission(2));
        root.then(Commands.literal("status").executes(ctx -> {
            String result = "归航贸易 %s · 掉落 %s | 搜获物 %d，房间 %d，供货 %d，会员 %d，枪械 %d，弹药 %d，扩展 %d，配件 %d。当前仅供试算。"
                    .formatted(TradeRules.VERSION, FindRules.LOOT_VERSION, catalog.loot().items().size(),
                            catalog.loot().rules().size(), catalog.count(GOODS), catalog.membership().size(),
                            catalog.count(GUN), catalog.count(AMMO), catalog.count(EXTRA), catalog.attachments().size());
            ctx.getSource().sendSuccess(() -> Component.literal(result), false);
            return 1;
        }));
        var preview = Commands.literal("preview");
        for (Outcome outcome : Outcome.values()) {
            boolean death = outcome == Outcome.DIED;
            preview.then(Commands.literal(death ? "death" : "extract").executes(ctx -> {
                var result = preview(catalog, outcome);
                var m = result.memory();
                String text = "%s试算 | 三色货单 %d G，外部记忆紫 %d、金 %d、红 %d。未写入账户。"
                        .formatted(death ? "阵亡" : "撤离", result.credits(), m.purple(), m.gold(), m.red());
                ctx.getSource().sendSuccess(() -> Component.literal(text), false);
                return 1;
            }));
        }
        event.getDispatcher().register(root.then(preview));
    }

    private static FindRules.Redemption preview(BundledCatalog catalog, Outcome outcome) {
        var owner = new UUID(0, 0);
        var ids = Set.of("greytrade:find/spindle", "greytrade:find/recorder", "greytrade:find/dossier");
        var pending = new java.util.HashMap<FindRules.Find, Long>();
        for (var item : catalog.loot().items()) if (ids.contains(item.id())) pending.put(item, 1L);
        var pouch = new FindRules.Pouch(owner, 0, pending, Map.of(), ids);
        var settled = FindRules.settle(pouch, owner, pouch.revision(), outcome);
        return FindRules.redeem(settled, owner, settled.revision());
    }
}
