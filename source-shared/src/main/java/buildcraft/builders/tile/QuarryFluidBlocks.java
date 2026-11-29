/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.builders.tile;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/** Classify standalone fluid blocks without treating waterlogged solids as fluid blocks. */
final class QuarryFluidBlocks {
    private QuarryFluidBlocks() {}

    static Fluid getStandaloneFluid(BlockState state) {
        FluidState fluidState = state.getFluidState();
        if (fluidState.isEmpty()) {
            return Fluids.EMPTY;
        }
        // Bubble columns are standalone water for quarry traversal even though their block identity differs from water.
        if (state.is(Blocks.BUBBLE_COLUMN)) {
            return fluidState.getType();
        }

        // FluidState is present for both a real fluid block and a waterlogged solid. Comparing the block with the
        // fluid's legacy block cleanly separates those cases without depending on the concrete LiquidBlock class.
        return fluidState.createLegacyBlock().getBlock() == state.getBlock() ? fluidState.getType() : Fluids.EMPTY;
    }
}
