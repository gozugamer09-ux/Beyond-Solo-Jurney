package com.beyondsolo.evaluation;

import com.beyondsolo.registry.ModBlockEntities;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * The appraiser: a crystal floating over a stone dais. Touch it to be evaluated (or to see your result again).
 *
 * <p>It looks the same from every side; its {@link #FACING} is the way the hall it stands in was turned (the front of
 * the Hunter Association's hall faces it), so the hall's desks can be found however a village built it
 * ({@code association.AssociationHall}).</p>
 */
public class EvaluationCrystalBlock extends Block implements EntityBlock {
    public static final MapCodec<EvaluationCrystalBlock> CODEC = simpleCodec(EvaluationCrystalBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape DAIS = Shapes.or(Block.box(1, 0, 1, 15, 3, 15), Block.box(3, 3, 3, 13, 5, 13));
    /** What you can aim at: the dais and the part of the crystal inside this block. */
    private static final VoxelShape SHAPE = Shapes.or(DAIS, Block.box(5, 5, 5, 11, 16, 11));
    /** What you bump into: the dais and the whole crystal, which reaches into the block above. */
    private static final VoxelShape COLLISION = Shapes.or(DAIS, Block.box(5, 5, 5, 11, 24, 11));

    public EvaluationCrystalBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return COLLISION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            EvaluationManager.interact(serverPlayer, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EvaluationCrystalBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (type != ModBlockEntities.EVALUATION_CRYSTAL.get()) return null;
        // the server's side: the association keeps a post at every crystal
        if (!level.isClientSide) return (lvl, pos, st, be) -> {
            com.beyondsolo.association.AssociationPosts.crystalTick(lvl, pos);
            com.beyondsolo.story.Kin.crystalTick(lvl, pos);
        };
        return (lvl, pos, st, be) -> EvaluationCrystalBlockEntity.clientTick(lvl, pos, st, (EvaluationCrystalBlockEntity) be);
    }

    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
        super.triggerEvent(state, level, pos, id, param);
        BlockEntity be = level.getBlockEntity(pos);
        return be != null && be.triggerEvent(id, param);
    }
}
