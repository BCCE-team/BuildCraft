package buildcraft.lib.platform.registry;
import java.util.Objects;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
public final class PlatformMenus {
    public static final int MAX_OPENING_BYTES=64*1024;
    private PlatformMenus(){}
    public static <T extends AbstractContainerMenu> MenuType<T> create(BCMenuFactory<T> factory){Objects.requireNonNull(factory);return new ExtendedScreenHandlerType<>((id,inventory,buf)->{if(buf.readableBytes()>MAX_OPENING_BYTES)throw new IllegalArgumentException("Menu payload too large");return factory.create(id,inventory,buf);});}
}