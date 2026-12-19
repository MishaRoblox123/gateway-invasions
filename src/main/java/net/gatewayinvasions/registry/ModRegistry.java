package net.gatewayinvasions.registry;

import net.gatewayinvasions.GatewayInvasions;
import net.gatewayinvasions.block.RiftStabilizerBlock;
import net.gatewayinvasions.block.RiftStabilizerBlockEntity;
import net.gatewayinvasions.block.RiftStabilizerItem;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/**
 * Registry for the Rift Stabilizer block, its item and its block entity.
 * Everything is registered on the mod bus from the mod constructor.
 */
public final class ModRegistry {

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(GatewayInvasions.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(GatewayInvasions.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
        DeferredRegister.create(NeoForgeRegistries.BLOCK_ENTITY_TYPES, GatewayInvasions.MODID);

    /**
     * The Rift Stabilizer block. Emits red light proportional to its level and drops
     * itself when mined with a pickaxe (mineable/pickaxe tag).
     */
    public static final DeferredBlock<RiftStabilizerBlock> RIFT_STABILIZER = BLOCKS.register("rift_stabilizer",
        () -> new RiftStabilizerBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_RED)
            .strength(5.0F, 1200.0F)
            .requiresCorrectToolForDrops()
            .sound(SoundType.METAL)
            .lightLevel(state -> state.getValue(RiftStabilizerBlock.LEVEL) * 4)));

    public static final DeferredItem<RiftStabilizerItem> RIFT_STABILIZER_ITEM =
        ITEMS.register("rift_stabilizer",
            () -> new RiftStabilizerItem(RIFT_STABILIZER.get(), new net.minecraft.world.item.Item.Properties()));

    public static final Supplier<BlockEntityType<RiftStabilizerBlockEntity>> RIFT_STABILIZER_BE =
        BLOCK_ENTITIES.register("rift_stabilizer",
            () -> BlockEntityType.Builder.of(RiftStabilizerBlockEntity::new, RIFT_STABILIZER.get()).build(null));

    private ModRegistry() {}
}
