package buildcraft.lib.compat.minecraft.render;

import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Path;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

/** CPU-owned mutable image with a managed 26.4 texture provider. */
public final class BCDynamicTexture264 implements AutoCloseable {
    private final NativeImage pixels;
    private TextureManager manager;
    private Identifier id;
    private boolean closed;

    public BCDynamicTexture264(int width, int height, boolean clear) {
        pixels = new NativeImage(width, height, clear);
    }

    public NativeImage getPixels() { return closed ? null : pixels; }

    public void register(TextureManager manager, Identifier id) {
        if (closed) throw new IllegalStateException("Closed dynamic texture");
        if (this.manager != null) throw new IllegalStateException("Already registered");
        this.manager = manager;
        this.id = id;
        manager.registerProvider(id, new Provider());
    }

    public void upload() {
        if (closed || manager == null) return;
        // Refresh only when the caller's map/preview is dirty. TextureManager
        // owns GPU handles, so release the old provider before replacing it.
        manager.release(id);
        manager.registerProvider(id, new Provider());
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (manager != null) manager.release(id);
        pixels.close();
        manager = null;
        id = null;
    }

    private record Snapshot(NativeImage image) implements TextureProvider.IntermediaryResources {
        @Override public void close() { image.close(); }
    }

    private final class Provider implements TextureProvider<Snapshot, TextureResources> {
        @Override public Snapshot prepareState(ResourceManager resources, Identifier identifier) {
            synchronized (BCDynamicTexture264.this) {
                if (closed) return missingState();
                NativeImage copy = new NativeImage(pixels.getWidth(), pixels.getHeight(), false);
                copy.copyFrom(pixels);
                return new Snapshot(copy);
            }
        }
        @Override public Snapshot missingState() { return new Snapshot(new NativeImage(1, 1, true)); }
        @Override public TextureResources createTexture(Snapshot state, Identifier identifier) {
            // Vanilla's ordinary GUI texture supplies the non-mipmapped GUI sampler.
            TextureHandle gui = manager.getTexture(Identifier.withDefaultNamespace("textures/gui/container/generic_54.png"));
            return TextureResources.from2dImage(identifier::toString, state.image(), gui.sampler());
        }
        @Override public void dumpContents(Identifier identifier, Path outputDirectory, TextureResources texture) {
            texture.dumpContents(identifier, outputDirectory);
        }
        @Override public void releaseTexture(TextureResources texture) { texture.close(); }
    }
}
