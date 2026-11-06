package io.github.miguellopesdel.rangi.shrine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

/**
 * The Black Heart on the shrine's altar. It cannot be broken, only taken: whoever reaches out
 * to it (use) receives Launch and Heart, and the heart leaves the altar.
 */
public final class BlackHeartBlock extends BaseEntityBlock {
    private static final VoxelShape SHAPE = box(3, 1, 3, 13, 15, 13);
    private static final Vector3f PURPLE = new Vector3f(0.55F, 0.1F, 0.9F);

    public BlackHeartBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlackHeartBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED; // drawn by its block entity renderer
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
            Shrines.take(server, pos, sp);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.6, z = pos.getZ() + 0.5;
        for (int i = 0; i < 2; i++) {
            level.addParticle(new DustParticleOptions(PURPLE, 0.8F), x + random.nextGaussian() * 0.3, y + random.nextGaussian() * 0.3,
                    z + random.nextGaussian() * 0.3, 0, 0.02, 0);
        }
        if (random.nextInt(4) == 0) {
            level.addParticle(ParticleTypes.SCULK_SOUL, x, y, z, random.nextGaussian() * 0.02, 0.04, random.nextGaussian() * 0.02);
        }
        if (random.nextInt(30) == 0) {
            level.playLocalSound(x, y, z, SoundEvents.WARDEN_HEARTBEAT, SoundSource.BLOCKS, 1.0F, 0.7F, false);
        }
    }
}
