package probe;

import java.util.*;
import java.nio.file.*;
import com.tacz.guns.api.item.*;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

final class TechProbe {
    static void run(ServerPlayer p, java.lang.reflect.Method factory) throws Exception {
        var level = p.serverLevel();
        for (var mode : List.of(net.minecraft.world.level.Explosion.BlockInteraction.KEEP,
                net.minecraft.world.level.Explosion.BlockInteraction.DESTROY)) {
            var center = new net.minecraft.core.BlockPos(8,80,8);
            for (int x=0;x<=8;x++) level.setBlockAndUpdate(center.offset(x,0,0),net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState());
            var blast = new com.tacz.guns.util.block.ProjectileExplosion(level,p,p,null,null,
                    8.5,80.5,8.5,4f,4f,false,mode);
            blast.explode();
            blast.finalizeExplosion(false);
            int broken = 0;
            for (int x=0;x<=8;x++) if (level.getBlockState(center.offset(x,0,0)).isAir()) broken++;
            System.out.println("BLAST "+mode+" "+broken);
            if ((broken==0)!=(mode==net.minecraft.world.level.Explosion.BlockInteraction.KEEP)
                    || level.getBlockState(center.offset(8,0,0)).isAir()) throw new AssertionError(mode);
        }
        var guns = new TreeMap<String,ItemStack>();
        for (String row : Files.readAllLines(Path.of("quotes.tsv"))) if (row.startsWith("GUN\t")) {
            String id = row.split("\t")[1];
            guns.put(id,(ItemStack)factory.invoke(null,p,id));
        }
        var change = factory.getDeclaringClass().getDeclaredMethod("change",List.class,ItemStack.class,long.class,boolean.class);
        change.setAccessible(true);
        var builtins = new TreeSet<String>();
        int replacements = 0;
        var prior = new HashMap<String,ItemStack>();
        for (String row : Files.readAllLines(Path.of("attachments.tsv")).subList(1,127)) {
            var id = ResourceLocation.parse(row.split("\t")[0]);
            var part = AttachmentItemBuilder.create().setId(id).setCount(1).build();
            if (!ItemStack.matches(part,(ItemStack)factory.invoke(null,p,id.toString()))) throw new AssertionError(row);
            var slots = new ArrayList<>(Collections.nCopies(36,new ItemStack(net.minecraft.world.item.Items.STONE,64)));
            slots.set(35,ItemStack.EMPTY);
            change.invoke(null,slots,part,1L,true);
            if (!ItemStack.matches(slots.get(35),part)) throw new AssertionError(row);
            try {
                change.invoke(null,slots,part,1L,true);
                throw new AssertionError("满包仍可交付 "+row);
            } catch (java.lang.reflect.InvocationTargetException ex) {
                if (!(ex.getCause() instanceof IllegalArgumentException)) throw ex;
            }
            var api = IAttachment.getIAttachmentOrNull(part);
            var type = api.getType(part);
            var saved = part.save(p.registryAccess());
            if (!id.equals(api.getAttachmentId(part)) || !ItemStack.matches(part,ItemStack.parse(p.registryAccess(),saved).orElseThrow()))
                throw new AssertionError(row);
            var hash = java.security.MessageDigest.getInstance("SHA-256").digest(saved.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var matches = new TreeSet<String>();
            for (var entry : guns.entrySet()) {
                var stack = entry.getValue().copy();
                var gun = IGun.getIGunOrNull(stack);
                if (!gun.allowAttachmentType(stack,type) || !gun.allowAttachment(stack,part)) continue;
                var builtin = gun.getBuiltInAttachmentId(stack,type);
                if (id.equals(builtin)) builtins.add(entry.getKey()+"/"+id);
                var previous = prior.put(entry.getKey()+"/"+type,part);
                if (previous!=null) {
                    gun.installAttachment(p.registryAccess(),stack,previous.copy());
                    if (!ItemStack.matches(gun.getAttachment(p.registryAccess(),stack,type),previous)) throw new AssertionError(row);
                    replacements++;
                }
                gun.installAttachment(p.registryAccess(),stack,part.copy());
                if (!id.equals(gun.getAttachmentId(stack,type))) throw new AssertionError(row);
                gun.unloadAttachment(p.registryAccess(),stack,type);
                if (!gun.getAttachment(p.registryAccess(),stack,type).isEmpty()) throw new AssertionError(row);
                if (!Objects.equals(builtin,gun.getBuiltInAttachmentId(stack,type))) throw new AssertionError(row);
                matches.add(entry.getKey());
            }
            System.out.println("TECH "+id+" "+type.name()+" "+part.getMaxStackSize()+" "+HexFormat.of().formatHex(hash)+" "+String.join(",",matches));
        }
        System.out.println("BUILTIN "+builtins+" replacements="+replacements);
        if (!builtins.equals(Set.of("tacz:aug/tacz:scope_aug_default","tacz:p90/tacz:sight_p90")) || replacements==0)
            throw new AssertionError(builtins);
    }
}
