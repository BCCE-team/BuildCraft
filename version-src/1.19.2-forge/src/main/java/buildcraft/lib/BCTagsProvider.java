package buildcraft.lib;

import buildcraft.lib.internal.debug.BCLog;
import buildcraft.energy.BCEnergy;
import buildcraft.energy.BCEnergyFluids;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.tags.BlockTagsProvider;
import net.minecraft.data.tags.FluidTagsProvider;
import net.minecraft.tags.BlockTags;
import net.minecraftforge.common.data.ExistingFileHelper;

public class BCTagsProvider {
	
	public static class BlockTag extends BlockTagsProvider{

		public BlockTag(DataGenerator p_126511_, ExistingFileHelper existingFileHelper) {
			super(p_126511_, BCLib.MODID, existingFileHelper);
		}

		@Override
		protected void addTags() {
			tag(BlockTags.MINEABLE_WITH_PICKAXE).add(BCMiningTags.pickaxeBlocks());
		}
		
		
	}
	

	public static class FluidTag extends FluidTagsProvider{

		public FluidTag(DataGenerator p_126511_, ExistingFileHelper existingFileHelper) {
			super(p_126511_, BCEnergy.MODID, existingFileHelper);
		}

		@Override
		protected void addTags() {
			if(BCEnergyFluids.crudeOil[0] != null) {
			tag(BCEnergyFluids.IS_OIL)
			.add(BCEnergyFluids.crudeOil)
			.add(BCEnergyFluids.SPOUT_OIL_SOURCE.get(), BCEnergyFluids.SPOUT_OIL_FLOWING.get())
			.add(BCEnergyFluids.oilDense)
			.add(BCEnergyFluids.oilDistilled)
			.add(BCEnergyFluids.oilHeavy)
			.add(BCEnergyFluids.oilResidue);
			tag(BCEnergyFluids.IS_FUEL)
			.add(BCEnergyFluids.fuelDense)
			.add(BCEnergyFluids.fuelGaseous)
			.add(BCEnergyFluids.fuelLight)
			.add(BCEnergyFluids.fuelMixedHeavy)
			.add(BCEnergyFluids.fuelMixedLight);
			}
			else
				BCLog.logger.debug("fail to add tag in FluidTagsProvider");
		}
		
	}

}
