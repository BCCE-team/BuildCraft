package buildcraft.lib.misc;
import javax.annotation.Nullable;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import buildcraft.lib.net.FabricServerState;
public final class ItemStackUtil {
    private static volatile RegistryAccess clientRegistries;
    private ItemStackUtil(){}
    public static CompoundTag getCustomData(ItemStack stack){return stack.hasTag()?stack.getTag().copy():new CompoundTag();}
    public static CompoundTag getCustomDataOrNull(ItemStack stack){return stack.hasTag()?stack.getTag().copy():null;}
    public static boolean hasCustomData(ItemStack stack){return stack.hasTag();}
    public static void setCustomData(ItemStack stack,@Nullable CompoundTag tag){stack.setTag(tag==null||tag.isEmpty()?null:tag.copy());}
    public static void setClientRegistryProvider(@Nullable HolderLookup.Provider access){clientRegistries=access instanceof RegistryAccess r?r:null;}
    public static RegistryAccess getActiveRegistryAccess(){var server=FabricServerState.current();return server==null?clientRegistries:server.registryAccess();}
    public static HolderLookup.Provider getActiveRegistryProvider(){return getActiveRegistryAccess();}
    public static HolderLookup.Provider requireActiveRegistryProvider(){return getActiveRegistryProvider();}
    public static CompoundTag saveOptional(ItemStack stack){return stack==null||stack.isEmpty()?new CompoundTag():stack.save(new CompoundTag());}
    public static CompoundTag saveOptional(ItemStack stack,HolderLookup.Provider access){return saveOptional(stack);}
    public static ItemStack parseOptional(@Nullable CompoundTag tag){return tag==null||tag.isEmpty()?ItemStack.EMPTY:ItemStack.of(normalizeLegacyNbt(tag));}
    public static ItemStack parseOptional(HolderLookup.Provider access,CompoundTag tag){return parseOptional(tag);}
    public static CompoundTag normalizeLegacyNbt(CompoundTag tag){CompoundTag out=tag.copy();if(!out.contains("Count")&&out.contains("count"))out.putByte("Count",(byte)Math.min(127,out.getInt("count")));return out;}
    public static void write(FriendlyByteBuf buf,ItemStack stack){buf.writeItem(stack);}
    public static ItemStack read(FriendlyByteBuf buf){return buf.readItem();}
    public static void writeOptional(FriendlyByteBuf buf,ItemStack stack){write(buf,stack);}
    public static ItemStack readOptional(FriendlyByteBuf buf){return read(buf);}
}