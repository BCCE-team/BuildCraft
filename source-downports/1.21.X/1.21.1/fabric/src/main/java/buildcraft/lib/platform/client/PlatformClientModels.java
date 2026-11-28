package buildcraft.lib.platform.client;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
public final class PlatformClientModels {
    private PlatformClientModels() {}
    public static ClientModelBaking.Additional additional(Consumer<ModelResourceLocation> callback) { return callback::accept; }
    public static ClientModelBaking.Completed completed(Map<ModelResourceLocation, BakedModel> models) { return new ClientModelBaking.Completed(models); }
    public static ClientModelBaking.Models models(Map<ModelResourceLocation, BakedModel> models) { return new ClientModelBaking.Models(models); }
}
