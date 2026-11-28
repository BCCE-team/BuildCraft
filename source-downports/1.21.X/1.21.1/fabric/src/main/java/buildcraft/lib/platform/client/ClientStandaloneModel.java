package buildcraft.lib.platform.client;
import java.util.Objects;
import java.util.function.Function;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.QuadCollection;
import net.minecraft.resources.ResourceLocation;

/** Stable BCCE model descriptor. A reload binds a loader key; later bakes use only this lookup. */
public final class ClientStandaloneModel {
    private final ResourceLocation location;
    private volatile Function<ModelManager, QuadCollection> lookup;
    public ClientStandaloneModel(ResourceLocation location) { this.location = Objects.requireNonNull(location); }
    public ResourceLocation location() { return location; }
    public void bind(Function<ModelManager, QuadCollection> lookup) { this.lookup = Objects.requireNonNull(lookup); }
    public QuadCollection get(ModelManager manager) {
        Function<ModelManager, QuadCollection> current = lookup;
        return current == null ? null : current.apply(manager);
    }
}
