package net.gatewayinvasions.block;

import net.gatewayinvasions.core.StabilizerTracker;
import net.gatewayinvasions.registry.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Block entity of the Rift Stabilizer: stores the stabilizer level in NBT
 * (survives world reload and server restarts), keeps the {@link StabilizerTracker}
 * up to date and emits the ambient red particle field while the chunk is loaded.
 */
public class RiftStabilizerBlockEntity extends BlockEntity {

    private static final String TAG_LEVEL = "Level";

    private int stabilizerLevel = 1;

    public RiftStabilizerBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.RIFT_STABILIZER_BE.get(), pos, state);
    }

    public int getStabilizerLevel() {
        return this.stabilizerLevel;
    }

    /** Applies a new level and refreshes the world stabilizer registry immediately. */
    public void setLevel(int newLevel) {
        this.stabilizerLevel = newLevel;
        this.setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            StabilizerTracker.update(serverLevel, this.worldPosition, newLevel);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(TAG_LEVEL, this.stabilizerLevel);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.stabilizerLevel = tag.contains(TAG_LEVEL) ? Math.max(1, Math.min(3, tag.getInt(TAG_LEVEL))) : 1;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level instanceof ServerLevel serverLevel) {
            StabilizerTracker.add(serverLevel, this.worldPosition, this.stabilizerLevel);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (this.level instanceof ServerLevel serverLevel) {
            StabilizerTracker.remove(serverLevel, this.worldPosition);
        }
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (this.level instanceof ServerLevel serverLevel) {
            StabilizerTracker.remove(serverLevel, this.worldPosition);
        }
    }

    /**
     * Server-side ambient particles: saturated red dust rising slowly from the block,
     * intensity scaling with the stabilizer level. Runs only while the chunk is loaded.
     */
    public static void serverTick(Level level, BlockPos pos, BlockState state, RiftStabilizerBlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel) || serverLevel.getGameTime() % 15 != 0) {
            return;
        }
        int stabilizerLevel = state.getValue(RiftStabilizerBlock.LEVEL);
        int count = 1 + stabilizerLevel;
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.6;
        double z = pos.getZ() + 0.5;
        double horizontalSpread = 0.45 + 0.1 * stabilizerLevel;
        // Small positive dy and low speed: the dust drifts slowly upwards.
        serverLevel.sendParticles(RiftStabilizerBlock.RED_DUST, x, y, z, count,
            horizontalSpread, 0.1, horizontalSpread, 0.02);
    }
}
