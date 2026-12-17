package io.github.nutant;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import com.mojang.serialization.MapCodec;

final class StationBlock extends BaseEntityBlock {

    StationBlock() {
        this(Properties.ofFullCopy(Blocks.CRAFTING_TABLE));
    }

    private StationBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<StationBlock> codec() {
        return simpleCodec(StationBlock::new);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StationEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                            BlockHitResult hit) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof StationEntity station) {
            server.openMenu(station, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock()) && !level.isClientSide && level.getBlockEntity(pos) instanceof StationEntity station) {
            for (int i = 0; i < StationEntity.UPGRADE_COUNT; i++) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), station.upgrade.extractItem(i, 1, false));
            for (int i = 0; i < station.buffer.getSlots(); i++) {
                Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), station.buffer.extractItem(i, Integer.MAX_VALUE, false));
            }
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
