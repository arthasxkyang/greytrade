package greytrade;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** 仅在当前商店界面内复用单件展示栈。价格和发货仍由服务端独立核验。 */
final class ShopModels {
    private record Preview(ItemStack stack, float width, float height) {}
    private static final Preview EMPTY = new Preview(ItemStack.EMPTY, 1, 1);
    private final Map<String, Preview> previews = new HashMap<>();
    private GuiGraphics layer;

    ItemStack stack(String key) {
        return preview(productId(key)).stack().copy();
    }

    private static String productId(String key) {
        return key != null && key.startsWith("kit:") ? key.substring(4).replaceFirst("/", ":") : key;
    }

    private Preview preview(String key) {
        if (key == null || key.isBlank() || key.equals(Market.PERMIT) || key.startsWith("greytrade:find/")) return EMPTY;
        return previews.computeIfAbsent(key, ShopModels::build);
    }

    private static Preview build(String key) {
        if (ResourceLocation.tryParse(key) == null) return EMPTY;
        try {
            var quote = Market.NORTH.get(key);
            if (quote != null || Market.TECH.containsKey(key)) {
                if (!ModList.get().isLoaded("tacz") || Minecraft.getInstance().level == null) return EMPTY;
                return TaCZ.build(key, quote);
            }
            return new Preview(Checkout.sample(key), 1, 1);
        } catch (RuntimeException | LinkageError ex) {
            LogUtils.getLogger().warn("无法生成商品展示栈 {}", key, ex);
            return EMPTY;
        }
    }

    /** 只在装有 TaCZ 的客户端链接枪包类型。 */
    private static final class TaCZ {
        static Preview build(String key, BundledCatalog.Quote quote) {
            var id = ResourceLocation.parse(key);
            var mc = Minecraft.getInstance();
            var item = quote == null ? North.attachment(key) : North.make(mc.level.registryAccess(), key, quote);
            ResourceLocation texture;
            if (quote == null) {
                texture = TimelessAPI.getClientAttachmentIndex(id).orElseThrow().getSlotTexture();
            } else if (quote.kind() == BundledCatalog.Kind.AMMO) {
                texture = TimelessAPI.getClientAmmoIndex(id).orElseThrow().getSlotTextureLocation();
            } else {
                texture = TimelessAPI.getGunDisplay(item).orElseThrow().getSlotTexture();
            }
            if (texture == null) return EMPTY;

            // 仅测量当前资源包的槽位图留白，用于矩形货架内等比放大。绘制始终走原物品渲染器。
            var resource = mc.getResourceManager().getResource(texture);
            if (resource.isPresent()) {
                try (var input = resource.get().open(); var image = NativeImage.read(input)) {
                    int w = image.getWidth(), h = image.getHeight();
                    if (w <= 512 && h <= 512) {
                        int dx = w, dy = h;
                        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                            if ((image.getPixelRGBA(x, y) >>> 24) == 0) continue;
                            dx = Math.min(dx, Math.min(x, w - 1 - x));
                            dy = Math.min(dy, Math.min(y, h - 1 - y));
                        }
                        if (dx == w) return EMPTY;
                        return new Preview(item, 1 - 2f * dx / w, 1 - 2f * dy / h);
                    }
                } catch (IOException ex) {
                    LogUtils.getLogger().debug("无法读取槽位图尺寸 {}", texture, ex);
                }
            }
            return new Preview(item, 1, 1);
        }
    }

    boolean draw(GuiGraphics g, String key, int x, int y, int size) {
        return draw(g, key, x, y, size, size);
    }

    boolean draw(GuiGraphics g, String key, int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) return false;
        key = productId(key);
        var preview = preview(key);
        if (preview.stack().isEmpty()) return false;
        float side = Math.min(width / preview.width(), height / preview.height());
        var matrix = g.pose().last().pose();
        // 1.21.1 的剪裁框使用屏幕坐标，不随界面平移和缩放。
        g.flush();
        g.enableScissor((int)Math.floor(matrix.m30() + x * matrix.m00()),
                (int)Math.floor(matrix.m31() + y * matrix.m11()),
                (int)Math.ceil(matrix.m30() + (x + width) * matrix.m00()),
                (int)Math.ceil(matrix.m31() + (y + height) * matrix.m11()));
        try {
            // 隔离第三方渲染器的矩阵栈，保留原版 GUI 深度，不随图标尺寸放大 Z。
            if (layer == null || layer.bufferSource() != g.bufferSource())
                layer = new GuiGraphics(Minecraft.getInstance(), g.bufferSource());
            var pose = layer.pose();
            pose.setIdentity();
            pose.mulPose(matrix);
            pose.translate(x + (width - side) / 2, y + (height - side) / 2, 0);
            pose.scale(side / 16, side / 16, 1);
            layer.renderItem(preview.stack(), 0, 0);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            layer = null;
            previews.put(key, EMPTY);
            Lighting.setupFor3DItems();
            LogUtils.getLogger().warn("商品渲染失败 {}", key, ex);
            return false;
        } finally {
            g.disableScissor();
        }
    }
}
