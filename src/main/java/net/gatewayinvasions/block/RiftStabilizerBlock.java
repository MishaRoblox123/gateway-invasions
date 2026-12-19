package net.gatewayinvasions.block;

import net.gatewayinvasions.registry.ModRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.joml.Vector3f;

import javax.annotation.Nullable;

/**
 * The Rift Stabilizer: a three-level block that prevents Gateway portals of certain
 * tiers from being generated (see {@link net.gatewayinvasions.core.StabilizerTracker}).
 *
 * <p>Level 1 blocks tier-1 portals, level 2 blocks tiers 1-2, level 3 blocks all tiers.
 * The level is stored in the block entity (NBT) and survives world reloads.
 *
 * <p>Right-click upgrades: diamond block (I -&gt; II), netherite block (II -&gt; III).
 * A wrong item or an already-maxed stabilizer consumes nothing.
 */
public class RiftStabilizerBlock extends Block implements EntityBlock {

    /** Blockstate property holding the current stabilizer level (1-3). */
    public static final IntegerProperty LEVEL = IntegerProperty.create("level", 1, 3);

    /** Bright red dust color shared by all stabilizer particles. */
    public static final DustParticleOptions RED_DUST = new DustParticleOptions(new Vector3f(0.85F, 0.02F, 0.02F), 1.0F);

    public RiftStabilizerBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(LEVEL, 1));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEVEL);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RiftStabilizerBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != ModRegistry.RIFT_STABILIZER_BE.get()) {
            return null;
        }
        // Server-side ambient particle ticker; safe cast because the type was just checked.
        // NeoForge's BlockEntityTicker.tick passes (level, pos, state, blockEntity).
        @SuppressWarnings("unchecked")
        BlockEntityTicker<T> ticker = (BlockEntityTicker<T>) (BlockEntityTicker<RiftStabilizerBlockEntity>)
            (lvl, pos1, state1, be) -> RiftStabilizerBlockEntity.serverTick(lvl, pos1, state1, be);
        return ticker;
    }

    /**
     * Right-click interaction: upgrades the stabilizer when the held item matches
     * (diamond block for I-&gt;II, netherite block for II-&gt;III).
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        int current = state.getValue(LEVEL);
        ItemStack held = player.getMainHandItem();

        if (current >= 3) {
            if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                serverPlayer.sendSystemMessage(net.minecraft.network.chat.Component
                    .translatable("msg.gatewayinvasions.stabilizer_max")
                    .withStyle(net.minecraft.ChatFormatting.RED));
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        boolean wantsUpgrade = current == 1 && held.is(Items.DIAMOND_BLOCK)
            || current == 2 && held.is(Items.NETHERITE_BLOCK);
        if (!wantsUpgrade) {
            // Wrong item for this level: nothing happens, the item is not consumed.
            return InteractionResult.PASS;
        }

        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }

        int newLevel = current + 1;
        held.shrink(1);
        level.setBlock(pos, state.setValue(LEVEL, newLevel), 3);

        RiftStabilizerBlockEntity be = level.getBlockEntity(pos) instanceof RiftStabilizerBlockEntity stabilizer
            ? stabilizer : null;
        if (be != null) {
            be.setLevel(newLevel);
        }

        playUpgradeEffects((ServerLevel) level, pos, newLevel);

        if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            serverPlayer.sendSystemMessage(net.minecraft.network.chat.Component
                .translatable(newLevel == 2 ? "msg.gatewayinvasions.stabilizer_upgraded2" : "msg.gatewayinvasions.stabilizer_upgraded3")
                .withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE));
        }
        return InteractionResult.CONSUME;
    }

    /**
     * Upgrade FX: a red flash, an expanding ring of red dust particles, an intense
     * rising column and the beacon activation sound (louder/deeper for level III).
     * All effects are server-side broadcasts, so nearby players see them.
     */
    private void playUpgradeEffects(ServerLevel level, BlockPos pos, int newLevel) {
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;

        // Expanding ring of red dust.
        int ringPoints = 20 + 10 * newLevel;
        for (int i = 0; i < ringPoints; i++) {
            double angle = (Math.PI * 2.0 * i) / ringPoints;
            double radius = 1.0 + 0.25 * newLevel;
            level.sendParticles(RED_DUST, x + Math.cos(angle) * radius, y, z + Math.sin(angle) * radius, 1, 0, 0, 0, 0);
        }

        // Intense rising column right after the upgrade.
        level.sendParticles(RED_DUST, x, y, z, 30 * newLevel, 0.6, 0.5, 0.6, 0.05);
        level.sendParticles(ParticleTypes.FLAME, x, y, z, 8 * newLevel, 0.4, 0.4, 0.4, 0.01);

        SoundEvent sound = SoundEvents.BEACON_ACTIVATE;
        float pitch = newLevel >= 3 ? 0.75F : 1.0F;
        float volume = newLevel >= 3 ? 1.5F : 1.0F;
        level.playSound(null, pos, sound, SoundSource.BLOCKS, volume, pitch);
    }
}
