package greytrade;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.player.Player;

/** 仅落地时存在的原版右键命中区。没有库存，不写入区块存档。 */
final class DropTarget extends Interaction {
    private final UUID owner,flight;

    DropTarget(ServerLevel level,UUID owner,WorldLedger.Flight f) {
        super(EntityType.INTERACTION,level);
        this.owner=owner;
        flight=f.id();
        var shape=new CompoundTag();
        shape.putFloat("width",1.04f);
        shape.putFloat("height",1f);
        shape.putBoolean("response",true);
        readAdditionalSaveData(shape);
        setPos(f.x()+.5,f.groundY(),f.z()+.5);
    }

    @Override public boolean shouldBeSaved() { return false; }
    @Override public boolean saveAsPassenger(CompoundTag tag) { return false; }
    @Override public boolean isAttackable() { return false; }
    @Override public InteractionResult interact(Player player,InteractionHand hand) {
        if (!isRemoved() && hand==InteractionHand.MAIN_HAND && player instanceof ServerPlayer p
                && Trips.book!=null && Trips.online(p)) Channel.openDrop(p,owner,flight);
        return InteractionResult.CONSUME;
    }
}
