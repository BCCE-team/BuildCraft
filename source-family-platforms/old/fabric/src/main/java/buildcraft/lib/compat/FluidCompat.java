package buildcraft.lib.compat;
import buildcraft.lib.fluid.FluidStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.*;
public final class FluidCompat {
    private FluidCompat(){}
    public static Component getDisplayName(FluidStack stack){return stack==null?Component.empty():stack.getDisplayName();}
    public static String getTranslationKey(FluidStack stack){return stack==null?"":stack.getTranslationKey();}
    public static CompoundTag saveOptional(FluidStack stack,HolderLookup.Provider access){return stack==null?new CompoundTag():stack.writeToNBT(new CompoundTag());}
    public static FluidStack parseOptional(HolderLookup.Provider access,CompoundTag original){
        if(original==null||original.isEmpty())return FluidStack.EMPTY;
        CompoundTag tag=original.contains("Fluid",Tag.TAG_COMPOUND)?original.getCompound("Fluid"):original;
        String name=tag.contains("FluidName")?tag.getString("FluidName"):tag.contains("id")?tag.getString("id"):tag.getString("FluidType");
        ResourceLocation id=ResourceLocation.tryParse(name);int amount=tag.contains("Amount")?tag.getInt("Amount"):tag.getInt("amount");
        if(id==null||amount<=0)return FluidStack.EMPTY;Fluid fluid=BuiltInRegistries.FLUID.getOptional(id).orElse(Fluids.EMPTY);if(fluid==Fluids.EMPTY)return FluidStack.EMPTY;
        CompoundTag payload=tag.contains("Tag",Tag.TAG_COMPOUND)?tag.getCompound("Tag"):tag.contains("tag",Tag.TAG_COMPOUND)?tag.getCompound("tag"):null;
        if(tag.contains("components",Tag.TAG_COMPOUND)){CompoundTag components=tag.getCompound("components");if(!components.isEmpty()){if(components.size()!=1||!components.contains("minecraft:custom_data",Tag.TAG_COMPOUND))return FluidStack.EMPTY;payload=components.getCompound("minecraft:custom_data");}}
        return new FluidStack(fluid,amount,payload);
    }
}