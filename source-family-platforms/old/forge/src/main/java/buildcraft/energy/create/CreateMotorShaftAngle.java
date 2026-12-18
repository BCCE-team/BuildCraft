package buildcraft.energy.create;

import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Uses Create's animation clock and phase at the actual coupled output. */
@OnlyIn(Dist.CLIENT)
final class CreateMotorShaftAngle {
    private CreateMotorShaftAngle() {}

    static float degrees(KineticBlockEntity motor, Direction output) {
        Level level = motor.getLevel();
        if (level == null || !level.isClientSide) return 0;
        Direction.Axis axis = output.getAxis();
        KineticBlockEntity phaseSource = motor;
        BlockPos neighborPos = motor.getBlockPos().relative(output);
        if (level.hasChunkAt(neighborPos)) {
            BlockState neighbor = level.getBlockState(neighborPos);
            if (neighbor.getBlock() instanceof IRotate rotation
                && rotation.getRotationAxis(neighbor) == axis
                && rotation.hasShaftTowards(level, neighborPos, neighbor, output.getOpposite())
                && level.getBlockEntity(neighborPos) instanceof KineticBlockEntity kinetic) {
                phaseSource = kinetic;
            }
        }

        //? if >=1.20.1 {
        float radians = KineticBlockEntityRenderer.getAngleForBe(phaseSource, phaseSource.getBlockPos(), axis);
        //? } else {
        /*?
        float radians = KineticBlockEntityRenderer.getAngleForTe(phaseSource, phaseSource.getBlockPos(), axis);
        ?*/
        //? }
        // The motor's local +Y is mapped to output, not necessarily to the positive world axis.
        return (float) Math.toDegrees(radians) * output.getAxisDirection().getStep();
    }
}
