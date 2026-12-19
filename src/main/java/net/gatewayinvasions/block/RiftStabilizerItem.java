package net.gatewayinvasions.block;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/**
 * Block item of the Rift Stabilizer. The item always represents a fresh level-I
 * stabilizer; the tooltip explains the device, its blocking range and the upgrade path.
 */
public class RiftStabilizerItem extends BlockItem {

    public RiftStabilizerItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("block.gatewayinvasions.rift_stabilizer.tooltip").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("block.gatewayinvasions.rift_stabilizer.level", "I").withStyle(ChatFormatting.DARK_RED));
        tooltip.add(Component.translatable("block.gatewayinvasions.rift_stabilizer.blocks1").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("block.gatewayinvasions.rift_stabilizer.upgrade_hint").withStyle(ChatFormatting.DARK_GRAY));
    }
}
