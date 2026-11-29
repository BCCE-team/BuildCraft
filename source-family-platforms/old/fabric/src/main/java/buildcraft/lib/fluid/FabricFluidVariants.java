package buildcraft.lib.fluid;
import buildcraft.api.v2.fluid.FluidComponentPayload;
import buildcraft.lib.internal.data.NbtSquishConstants;
import buildcraft.lib.nbt.NbtSquisher;
import java.util.Optional;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.*;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
public final class FabricFluidVariants {
    public static final ResourceLocation COMPONENT_FORMAT=new ResourceLocation("buildcraftlib","forge_fluid_nbt");
    private FabricFluidVariants(){}
    public static Optional<buildcraft.api.v2.fluid.FluidVariant> toApi(FluidVariant variant,HolderLookup.Provider ignored){
        if(variant==null||variant.isBlank())return Optional.empty();ResourceLocation id=BuiltInRegistries.FLUID.getKey(variant.getFluid());if(id==null)return Optional.empty();
        CompoundTag tag=variant.getNbt();if(tag==null||tag.isEmpty())return Optional.of(buildcraft.api.v2.fluid.FluidVariant.of(id));
        try{return Optional.of(buildcraft.api.v2.fluid.FluidVariant.of(id,FluidComponentPayload.of(COMPONENT_FORMAT,NbtSquisher.squish(tag,NbtSquishConstants.VANILLA))));}catch(RuntimeException invalid){return Optional.empty();}
    }
    public static Optional<FluidVariant> fromApi(buildcraft.api.v2.fluid.FluidVariant variant,HolderLookup.Provider ignored){
        if(variant==null)return Optional.empty();Fluid fluid=BuiltInRegistries.FLUID.getOptional(variant.fluidId()).orElse(Fluids.EMPTY);if(fluid==Fluids.EMPTY)return Optional.empty();
        var payload=variant.components();if(payload.isEmpty())return Optional.of(FluidVariant.of(fluid));if(!payload.formatId().filter(COMPONENT_FORMAT::equals).isPresent())return Optional.empty();
        try{return Optional.of(FluidVariant.of(fluid,NbtSquisher.expand(payload.copyCanonicalBytes())));}catch(Exception invalid){return Optional.empty();}
    }
}