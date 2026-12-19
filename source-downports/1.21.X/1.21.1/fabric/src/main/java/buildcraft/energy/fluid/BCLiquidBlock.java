package buildcraft.energy.fluid;

import buildcraft.energy.event.ChristmasNames;

import java.util.Optional;
import buildcraft.energy.BCEnergyConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.phys.Vec3;

public class BCLiquidBlock extends LiquidBlock {
	
    private final FlowingFluid sourceFluid;
    // One drag/push application per entity tick, even across adjacent fluid blocks.
    private static final java.util.Map<Entity, Long> LAST_MOTION = new java.util.WeakHashMap<>();
    private static boolean firstMotion(Entity entity, long tick) {
        synchronized (LAST_MOTION) {
            Long previous = LAST_MOTION.put(entity, tick);
            return previous == null || previous.longValue() != tick;
        }
    }
	public final boolean isStick;
	public final int igniteOdds;
	public final int burnOdds;

	public BCLiquidBlock(FlowingFluid source, Properties propertes, boolean isStick, int igniteOdds, int burnOdds) {
		super(source, propertes);
        this.sourceFluid = source;
		this.isStick = isStick;
		this.igniteOdds = igniteOdds;
		this.burnOdds = burnOdds;
	}

    @Override
    public String getDescriptionId() {
        // Use the same localized petroleum key as the native Fabric fluid name handler.
        return buildcraft.energy.OilIndustry.petroleumFluidDescriptionId(
            net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(sourceFluid).getPath());
    }

	@Override
	public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
		if(BCEnergyConfig.oilIsSticky && isStick)
			entity.makeStuckInBlock(state	, new Vec3(0.25D, (double)0.05F, 0.25D));
		if (sourceFluid instanceof buildcraft.lib.fluid.BCFluid bc && bc.getHeatValue() >= 2) {
			entity.lavaHurt();
		}
	}

	@Override
	public Optional<SoundEvent> getPickupSound() {
		return super.getPickupSound();
	}

	public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return BCEnergyConfig.enableOilBurn ? igniteOdds : 0;
	}
	
	public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction direction)
    {
        return BCEnergyConfig.enableOilBurn ? burnOdds : 0;
    }

	public boolean isFireSource(BlockState state, LevelReader level, BlockPos pos, Direction direction) {
		return false;//BCEnergyConfig.enableOilBurn && igniteOdds > 0;
	}
	
    @Override
    public net.minecraft.network.chat.MutableComponent getName() {
        var festive = ChristmasNames.festiveFluidDescription(getDescriptionId());
        return festive == null ? super.getName() : festive;
    }
}
