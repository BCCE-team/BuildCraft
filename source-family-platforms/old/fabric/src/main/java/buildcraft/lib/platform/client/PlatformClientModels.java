package buildcraft.lib.platform.client;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
public final class PlatformClientModels {
    private PlatformClientModels() {}
    public static ClientModelBaking.Additional additional(Consumer<ResourceLocation> callback) { return callback::accept; }
    public static ClientModelBaking.Completed completed(Map<ResourceLocation, BakedModel> models) { return new ClientModelBaking.Completed(models); }
    public static ClientModelBaking.Models models(Map<ResourceLocation, BakedModel> models) { return new ClientModelBaking.Models(models); }
}
