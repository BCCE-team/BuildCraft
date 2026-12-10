"""Migrate maintained GameTest assertions to the single-fluid model in 26.4.

Called only by the 26.4 transform, not by older targets or production Java.
Keep the original test registrations, methods, timeouts and assertions; a
source Fluid and a flowing FluidState are no longer distinct registry objects.
"""
from __future__ import annotations


def migrate_gametest_calls(text: str, *, relative: str, platform: str) -> str:
    if not relative.replace('\\', '/').startswith('src/gametest/java/'):
        return text

    if relative.endswith('/BuildCraftLogicGameTests.java'):
        # Tank#getFluidType is BCCE's own accessor and still returns Fluid.
        if platform == 'neoforge':
            text = text.replace('tank.getFluidType().getFluidType() == oil.getFluidType()',
                                'tank.getFluidType() == oil')
            text = text.replace('((Fluid) readField(pump, "scanFluid")).getFluidType() == oil.getFluidType()',
                                'readField(pump, "scanFluid") == oil')
            text = text.replace('((Fluid) readField(pump, "scanFluid")).getFluidType()\n                == BCEnergyFluids.OIL_SOURCE.get(0).get().getFluidType()',
                                'readField(pump, "scanFluid") == BCEnergyFluids.OIL_SOURCE.get(0).get()')
        # Fluid#getBucket returns ResourceKey<Item>, not Item. Resolve the real
        # item; keep the checks for successful transfer and returned empty bucket.
        text = text.replace('new ItemStack(fuel.getBucket())',
                            'new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(fuel.getBucket()))')
        # Comparing the Fluid alone no longer proves a world source survived.
        text = text.replace('helper.getLevel().getFluidState(helper.absolutePos(intake)).getType() == Fluids.WATER,',
                            'helper.getLevel().getFluidState(helper.absolutePos(intake)).isSource()\n                && helper.getLevel().getFluidState(helper.absolutePos(intake)).getType() == Fluids.WATER,')
        text = text.replace('require(helper, helper.getLevel().getFluidState(absolute).getType() == Fluids.WATER,',
                            'require(helper, helper.getLevel().getFluidState(absolute).isSource()\n                && helper.getLevel().getFluidState(absolute).getType() == Fluids.WATER,')

    if relative.endswith('/BuildCraftGameTests.java'):
        text = text.replace('if (helper.getLevel().getFluidState(helper.absolutePos(oilPos)).getType() != oil) {',
                            'if (!helper.getLevel().getFluidState(helper.absolutePos(oilPos)).isSource()\n                    || helper.getLevel().getFluidState(helper.absolutePos(oilPos)).getType() != oil) {')
        text = text.replace('if (!helper.getLevel().getBlockState(helper.absolutePos(waterPos)).is(Blocks.WATER)) {',
                            'if (!helper.getLevel().getBlockState(helper.absolutePos(waterPos)).is(Blocks.WATER)\n                    || !helper.getLevel().getFluidState(helper.absolutePos(waterPos)).isSource()) {')
        if platform == 'fabric':
            text = text.replace('Fluid flowing = source.getFlowing();', 'var flowing = source.getFlowing(7);')
            old = '''            // Fabric has no NeoForge FluidType registry. Verify the native source/flowing
            // family and its initialized canonical source instead of counting FluidTypes.
            Identifier expectedFlowingId = Identifier.fromNamespaceAndPath(
                fluidId.getNamespace(), fluidId.getPath() + "_flowing");
            if (BCEnergyFluids.allFluids.get(index) != source
                || source.getSource() != source
                || flowing == null || flowing == source
                || !expectedFlowingId.equals(BuiltInRegistries.FLUID.getKey(flowing))
                || !flowing.isSame(source)) {'''
            new = '''            // Source and flowing states now belong to the same registered fluid.
            if (BCEnergyFluids.allFluids.get(index) != source
                || !source.getSource().isSource() || source.getSource().getType() != source
                || flowing.isSource() || flowing.getType() != source
                || flowing.getAmount() != 7) {'''
            text = text.replace(old, new)
        else:
            text = text.replace('Identifier fluidId = BuiltInRegistries.FLUID.getKey(BCEnergyFluids.OIL_SOURCE.get(index).get());',
                                'var source = BCEnergyFluids.OIL_SOURCE.get(index).get();\n            var flowing = source.getFlowing(7);\n            Identifier fluidId = BuiltInRegistries.FLUID.getKey(source);')
            old = '''                helper.fail("energy fluid family " + index + " contains an unregistered object");
                return;
            }'''
            text = text.replace(old, old + '''
            // NeoForge's old FluidType registry is gone; BCFluid owns its physics.
            if (source.bcPhysics() != BCEnergyFluids.OIL_TYPE.get(index)
                || !source.getSource().isSource() || source.getSource().getType() != source
                || flowing.isSource() || flowing.getType() != source
                || flowing.getAmount() != 7) {
                helper.fail("energy fluid family " + index + " has incomplete native source/flowing registration");
                return;
            }''')
        # Registry getKey can return the default entry for an unknown object.
        # Verify the exact entry IDs and both native states' block association,
        # and resolve the bucket resource key back to the registered bucket.
        old = '''            if (fluidId == null || blockId == null || itemId == null) {'''
        new = '''            if (!BCEnergyFluids.OIL_SOURCE.get(index).getId().equals(fluidId)
                || !BCEnergyFluids.OIL_BLOCK.get(index).getId().equals(blockId)
                || !BCEnergyFluids.OIL_BUCKET.get(index).getId().equals(itemId)
                || BuiltInRegistries.FLUID.getValue(fluidId) != source
                || BuiltInRegistries.ITEM.getValue(source.getBucket()) != BCEnergyFluids.OIL_BUCKET.get(index).get()
                || source.getSource().createLegacyBlock().getBlock() != BCEnergyFluids.OIL_BLOCK.get(index).get()
                || flowing.createLegacyBlock().getBlock() != BCEnergyFluids.OIL_BLOCK.get(index).get()) {'''
        text = text.replace(old, new)

    if relative.endswith('/WaterloggingGameTests.java'):
        for var in ('wet', 'stored'):
            text = text.replace(f'{var}.getFluidState().getType() != Fluids.WATER',
                                f'!{var}.getFluidState().isSource() || {var}.getFluidState().getType() != Fluids.WATER')
    if relative.endswith('/SystemFluidReconfigurationGameTests.java'):
        text = text.replace('require(helper, helper.getLevel().getFluidState(absolute).getType() == Fluids.WATER',
                            'require(helper, helper.getLevel().getFluidState(absolute).isSource()\n                && helper.getLevel().getFluidState(absolute).getType() == Fluids.WATER')

    return text
