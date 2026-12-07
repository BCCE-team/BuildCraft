//? if ==1.21.1 {
package buildcraft.compat.projecte;

import moze_intel.projecte.api.mapper.EMCMapper;
import moze_intel.projecte.api.mapper.IEMCMapper;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.packs.resources.ResourceManager;

@EMCMapper(requiredMods = "buildcraftlib")
public final class BuildCraftMachineMapper implements IEMCMapper<NormalizedSimpleStack, Long> {
    @Override public String getName() { return "BuildCraftMachines"; }
    @Override public String getDescription() { return "BuildCraft API v2 assembly, programming and integration recipes."; }
    @Override public String getTranslationKey() { return "buildcraft.projecte.machines"; }

    @Override
    public void addMappings(IMappingCollector<NormalizedSimpleStack, Long> collector, ReloadableServerResources resources,
                            RegistryAccess registries, ResourceManager resourceManager) {
        MachineRecipeMappings.map(collector);
    }
}
//?}
