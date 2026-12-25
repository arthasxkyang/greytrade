package greytrade;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 每种搜获物独立注册。回收只认物品类型，改名和其他组件不改变品类或单价。 */
final class FindItems {
    private static final Map<FindRules.Find, DeferredItem<FindItem>> ITEMS = new HashMap<>();

    private FindItems() {}

    static void register(IEventBus bus, FindRules.Catalog catalog) {
        var items = DeferredRegister.createItems("greytrade");
        for (var find : catalog.items()) {
            var path = ResourceLocation.parse(find.id()).getPath();
            ITEMS.put(find, items.register(path, () -> new FindItem(find)));
        }
        items.register(bus);
    }

    static ItemStack stack(FindRules.Find find, int count) {
        var item = ITEMS.get(find);
        if (item == null || count < 1 || count > Item.DEFAULT_MAX_STACK_SIZE)
            throw new IllegalArgumentException("搜获物或堆叠数量无效");
        return new ItemStack(item.get(), count);
    }

    static FindRules.Find find(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof FindItem item ? item.find : null;
    }

    private static final class FindItem extends Item {
        private final FindRules.Find find;
        private final ChatFormatting grade;

        FindItem(FindRules.Find find) {
            super(new Item.Properties());
            this.find = find;
            grade = switch (find.color()) {
                case "灰" -> ChatFormatting.GRAY;
                case "绿" -> ChatFormatting.GREEN;
                case "蓝" -> ChatFormatting.AQUA;
                case "紫" -> ChatFormatting.LIGHT_PURPLE;
                case "金" -> ChatFormatting.GOLD;
                case "红" -> ChatFormatting.RED;
                default -> throw new IllegalArgumentException("未知搜获物品质");
            };
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            var color = Component.translatable("tooltip.greytrade.grade." + grade.getName());
            lines.add(Component.translatable("tooltip.greytrade.find", color, find.credits()).withStyle(grade));
            if (!find.reward(1).equals(FindRules.Memory.ZERO))
                lines.add(Component.translatable("tooltip.greytrade.memory", color).withStyle(grade));
        }
    }
}
