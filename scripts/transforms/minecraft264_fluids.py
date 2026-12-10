"""26.4 fluid call-site migration; BuildCraft volume remains in millibuckets."""
from __future__ import annotations

import re

_PHYSICS = 'buildcraft.lib.fluid.FluidPhysics264'


def migrate_fluid_calls(text: str, *, relative: str, platform: str) -> str:
    if platform == 'fabric':
        if relative.endswith('/FabricFactoryFluidPlacement.java'):
            text = text.replace('        if (fluid instanceof FlowingFluid flowing) fluid = flowing.getSource();\n', '')
        if relative.endswith('/BuildCraftGameTests.java'):
            text = text.replace('Fluid flowing = source.getFlowing();', 'var flowing = source.getFlowing(7);')
            text = re.sub(r'Identifier expectedFlowingId = Identifier.fromNamespaceAndPath\(\s*fluidId.getNamespace\(\), fluidId.getPath\(\) \+ "_flowing"\);\s*', '', text)
            text = text.replace('source.getSource() != source', '!source.getSource().isSource() || source.getSource().getType() != source')
            text = text.replace('flowing == null || flowing == source', 'flowing.isSource() || flowing.getType() != source')
            text = text.replace('                || !expectedFlowingId.equals(BuiltInRegistries.FLUID.getKey(flowing))\n', '')
            text = text.replace('                || !flowing.isSame(source)', '                || flowing.getAmount() != 7')
        return text
    text = text.replace('net.neoforged.neoforge.fluids.FluidType.BUCKET_VOLUME', _PHYSICS + '.BUCKET_VOLUME')
    text = text.replace('FluidType.BUCKET_VOLUME', _PHYSICS + '.BUCKET_VOLUME')
    text = text.replace('import net.neoforged.neoforge.fluids.FluidType;\n', '')
    # All remaining fluid properties accessed by machines use these short
    # receiver paths. Keep Tank#getFluidType, which is an unrelated BC API.
    receiver = r'(?<![\w.])(?:\w+\.)*\w+(?:\.getFluid\(\)|\.getType\(\)|\.getFluidState\(\))*'
    for old, new in (('getDensity', 'density'), ('getViscosity', 'viscosity'),
                     ('isLighterThanAir', 'isLighterThanAir'), ('getTemperature', 'temperature')):
        text = re.sub(rf'({receiver})\.getFluidType\(\)\.{old}\(\)',
                      lambda m: f'{_PHYSICS}.{new}({m.group(1)})', text)
    text = re.sub(r'\.getFluidType\(\)\.getLightLevel\([^()]*\)', '.getLightEmission()', text)
    text = text.replace('.getFluidType().getDescriptionId()', '.getDescriptionId()')
    text = text.replace('.getFluidType().getDescription()', '.getDescription()')
    text = text.replace('fluid.getFluidType().getBucket(fluid)', 'fluid.getFluid().getBucket(fluid)')
    text = re.sub(r'\.getFluidType\(\)\.getSound\(\w+, (SoundActions\.\w+)\)', r'.getSound(\1)', text)
    if relative.endswith('/FluidCompatRegistry.java'):
        text = text.replace('first.getFluidType() == second.getFluidType()', 'first == second')
    if relative.endswith('/PreviewFluidRenderer.java'):
        text = text.replace('state.getFluidState().getType().getFluidType() == fluid.getFluidType()', 'state.getFluidState().getType() == fluid')
    if relative.endswith('/TilePump.java'):
        text = text.replace('Map<FluidType, IntakeCandidate>', 'Map<Fluid, IntakeCandidate>')
        text = text.replace('FluidType type = fluid.getFluidType()', 'Fluid type = fluid')
        text = text.replace('fluid.getFluidType() != candidate.fluid.getFluidType()', 'fluid != candidate.fluid')
        text = text.replace('var scanType = scanFluid.getFluidType()', 'var scanType = scanFluid')
        text = text.replace('fluidState.getFluidType() != scanType', 'fluidState.getType() != scanType')
        text = text.replace('current.getFluidType() != scanFluid.getFluidType()', 'current != scanFluid')
    if relative.endswith(('/PreviewFluidRenderer.java', '/FluidSpriteType.java')):
        text = text.replace('import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;\n', '')
    return text
