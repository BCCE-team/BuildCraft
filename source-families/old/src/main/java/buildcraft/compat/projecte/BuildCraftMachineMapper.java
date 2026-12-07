package buildcraft.compat.projecte;

import moze_intel.projecte.api.mapper.EMCMapper;
import moze_intel.projecte.api.mapper.IEMCMapper;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
//? if >=1.20 {
import net.minecraft.core.RegistryAccess;
//?}
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.ResourceManager;

@EMCMapper(requiredMods = "buildcraftlib")
public final class BuildCraftMachineMapper implements IEMCMapper<NormalizedSimpleStack, Long> {
    @Override public String getName() { return "BuildCraftMachines"; }
    @Override public String getDescription() { return "BuildCraft API v2 assembly, programming and integration recipes."; }
    @Override
    //? if <1.20 {
    public void addMappings(IMappingCollector<NormalizedSimpleStack, Long> collector, CommentedFileConfig config,
                            ReloadableServerResources resources, ResourceManager resourceManager) {
    //?} else {
    public void addMappings(IMappingCollector<NormalizedSimpleStack, Long> collector, CommentedFileConfig config,
                            ReloadableServerResources resources, RegistryAccess registries, ResourceManager resourceManager) {
    //?}
        MachineRecipeMappings.map(collector);
    }
}
