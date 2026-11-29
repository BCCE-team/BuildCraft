package buildcraft.lib.fluid;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
/** Owned millibucket value; native Fabric Transfer identity is fluid + NBT on 1.20.1. */
public final class FluidStack {
    public static final FluidStack EMPTY=new FluidStack(Fluids.EMPTY,0);
    private final Fluid fluid; private CompoundTag tag; private int amount;
    public FluidStack(Fluid fluid,int amount){this(fluid,amount,null);}
    public FluidStack(Fluid fluid,int amount,@Nullable CompoundTag tag){this.fluid=Objects.requireNonNull(fluid);this.amount=Math.max(0,amount);this.tag=tag==null||tag.isEmpty()?null:tag.copy();}
    public FluidStack(Holder<Fluid> fluid,int amount,CompoundTag tag){this(fluid.value(),amount,tag);}
    public Fluid getFluid(){return fluid;}
    public int getAmount(){return isEmpty()?0:amount;}
    public boolean isEmpty(){return fluid==Fluids.EMPTY||amount<=0;}
    public CompoundTag getTag(){return tag==null?null:tag.copy();}
    public CompoundTag getComponents(){return getTag();}
    public CompoundTag getComponentsPatch(){return getTag();}
    public boolean hasTag(){return tag!=null&&!tag.isEmpty();}
    public void setTag(CompoundTag tag){if(this==EMPTY)throw new IllegalStateException("Empty stack");this.tag=tag==null||tag.isEmpty()?null:tag.copy();}
    public void setAmount(int amount){if(this==EMPTY)throw new IllegalStateException("Empty stack");this.amount=Math.max(0,amount);}
    public void grow(int amount){if(amount<0)throw new IllegalArgumentException();setAmount(Math.addExact(this.amount,amount));}
    public void shrink(int amount){if(amount<0)throw new IllegalArgumentException();setAmount(Math.max(0,this.amount-amount));}
    public FluidStack copy(){return isEmpty()?EMPTY:new FluidStack(fluid,amount,tag);}
    public FluidStack copyWithAmount(int count){return count<=0||isEmpty()?EMPTY:new FluidStack(fluid,count,tag);}
    public Component getDisplayName(){return isEmpty()?Component.empty():FluidVariantAttributes.getName(FluidVariant.of(fluid,tag));}
    public Component getHoverName(){return getDisplayName();}
    public String getTranslationKey(){return getDescriptionId();}
    public String getDescriptionId(){ResourceLocation id=BuiltInRegistries.FLUID.getKey(fluid);return "fluid."+id.getNamespace()+"."+id.getPath();}
    public static boolean isSameFluidSameComponents(FluidStack a,FluidStack b){return a==b||a!=null&&b!=null&&a.fluid==b.fluid&&Objects.equals(a.tag,b.tag);}
    public static boolean areFluidStackTagsEqual(FluidStack a,FluidStack b){return Objects.equals(a.tag,b.tag);}
    public boolean isFluidEqual(FluidStack other){return isSameFluidSameComponents(this,other);}
    public boolean isFluidStackIdentical(FluidStack other){return isFluidEqual(other)&&getAmount()==other.getAmount();}
    public boolean containsFluid(FluidStack other){return isFluidEqual(other)&&getAmount()>=other.getAmount();}
    public static int hashFluidAndComponents(FluidStack stack){return stack==null?0:Objects.hash(stack.fluid,stack.tag);}
    public boolean equals(Object other){return other instanceof FluidStack s&&isFluidStackIdentical(s);}
    public int hashCode(){return Objects.hash(fluid,getAmount(),tag);}
    public CompoundTag writeToNBT(CompoundTag out){if(!isEmpty()){out.putString("FluidName",BuiltInRegistries.FLUID.getKey(fluid).toString());out.putInt("Amount",getAmount());if(hasTag())out.put("Tag",tag.copy());}return out;}
    public static FluidStack loadFluidStackFromNBT(CompoundTag tag){return buildcraft.lib.compat.FluidCompat.parseOptional(null,tag);}
    public CompoundTag saveOptional(HolderLookup.Provider access){return writeToNBT(new CompoundTag());}
    public static FluidStack parseOptional(HolderLookup.Provider access,CompoundTag tag){return loadFluidStackFromNBT(tag);}
}