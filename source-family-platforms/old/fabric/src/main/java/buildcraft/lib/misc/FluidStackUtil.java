package buildcraft.lib.misc;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.material.Fluid;
import buildcraft.lib.fluid.FluidStack;
import buildcraft.lib.compat.FluidCompat;
public final class FluidStackUtil {
    private FluidStackUtil(){}
    public static CompoundTag saveOptional(FluidStack stack){return FluidCompat.saveOptional(stack,null);}
    public static CompoundTag saveOptional(FluidStack stack,HolderLookup.Provider access){return saveOptional(stack);}
    public static FluidStack parseOptional(CompoundTag tag){return FluidCompat.parseOptional(null,tag);}
    public static FluidStack parseOptional(HolderLookup.Provider access,CompoundTag tag){return parseOptional(tag);}
    public static CompoundTag normalizeLegacyNbt(CompoundTag tag){return saveOptional(parseOptional(tag));}
    public static FluidStack copyWithFluid(FluidStack stack,Fluid fluid){return stack.isEmpty()?FluidStack.EMPTY:new FluidStack(fluid,stack.getAmount(),stack.getTag());}
    public static void write(FriendlyByteBuf buf,FluidStack stack){buf.writeNbt(saveOptional(stack));}
    public static FluidStack read(FriendlyByteBuf buf){return parseOptional(buf.readNbt());}
}