package buildcraft.lib.recipe;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
public final class FabricMachineRecipeReload implements IdentifiableResourceReloadListener {
    private final MachineRecipeDatapackReloadListener delegate = new MachineRecipeDatapackReloadListener();
    public ResourceLocation getFabricId() { return ResourceLocation.fromNamespaceAndPath("buildcraftlib", "machine_recipes"); }
    public CompletableFuture<Void> reload(PreparableReloadListener.PreparationBarrier barrier, ResourceManager manager, ProfilerFiller prep, ProfilerFiller apply, Executor background, Executor game) {
        return delegate.reload(barrier, manager, prep, apply, background, game);
    }
}
