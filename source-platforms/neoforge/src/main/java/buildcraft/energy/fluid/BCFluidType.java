package buildcraft.energy.fluid;

import buildcraft.energy.event.ChristmasNames;
import buildcraft.energy.event.ChristmasPetroleum;

import net.minecraft.resources.ResourceLocation;
//? if <1.21.9 {
import java.util.function.Consumer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import org.joml.Vector3f;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
//?} else if mc_26_x {
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForgeMod;
//?}
import net.neoforged.neoforge.fluids.FluidType;

public class BCFluidType extends FluidType{

    @Override
    public net.minecraft.network.chat.Component getDescription() {
        var festive = ChristmasNames.festiveFluidDescription(super.getDescriptionId());
        return festive == null ? super.getDescription() : festive;
    }

    @Override
    public net.minecraft.network.chat.Component getDescription(net.neoforged.neoforge.fluids.FluidStack stack) {
        var festive = ChristmasNames.festiveFluidDescription(super.getDescriptionId());
        return festive == null ? super.getDescription(stack) : festive;
    }

    @Override
    public String getDescriptionId() {
        return buildcraft.energy.OilIndustry.fluidDescriptionId(super.getDescriptionId());
    }

    //store fluid type, but no temperature
    private final ResourceLocation stillTexture;
    private final ResourceLocation flowTexture;
    private final int tintColor;
    private final int fogColor;
    private final float fogDistance;
    private ChristmasPetroleum.Palette christmasPalette;
    private int christmasHeat;

    public BCFluidType(Properties properties, ResourceLocation stillTexture, ResourceLocation flowTexture,
            int tintColor, int fogColor, float fogDistance) {
        super(properties);
        this.stillTexture = stillTexture;
        this.flowTexture = flowTexture;
        this.tintColor = tintColor;
        this.fogColor = fogColor;
        this.fogDistance = fogDistance;
    }

    public BCFluidType withChristmasPetroleum(String family, int heat) {
        christmasPalette = ChristmasPetroleum.palette(family);
        christmasHeat = heat;
        return this;
    }

    public boolean usesHolidayLiquidFlow() {
        return super.getDensity() < 0 && christmasActive();
    }

    private boolean christmasActive() {
        return ChristmasPetroleum.active(christmasPalette);
    }

    @Override
    public int getDensity() {
        return ChristmasPetroleum.density(christmasPalette, super.getDensity());
    }


    private ResourceLocation holidayTexture(ResourceLocation texture) {
        if (!christmasActive()) return texture;
        String path = buildcraft.energy.client.ChristmasFluidSprites.path(texture.getPath());
        return ResourceLocation.fromNamespaceAndPath(texture.getNamespace(), path);
    }

    public ResourceLocation getStillTextureLocation() {
        return holidayTexture(stillTexture);
    }

    public ResourceLocation getFlowTextureLocation() {
        return holidayTexture(flowTexture);
    }

    public int getFluidTintColor() {
        return tintColor;
    }

    public int getFogColor() {
        return christmasActive() ? BCFluidFog.color(christmasPalette.light(), christmasPalette.dark(), christmasHeat) : fogColor;
    }

    public float getFogDistance() {
        return christmasActive() ? BCFluidFog.distance(getDensity()) : fogDistance;
    }

    //? if mc_26_x {
    /**
     * NeoForge 26.x no longer gives non-waterlike custom fluids the vanilla water travel fallback.
     * BuildCraft fluids historically used that fallback, while sticky oil applies its additional slowdown
     * through {@link BCLiquidBlock#entityInside}. Reproduce the vanilla water-travel step here without
     * marking oil as water-like (which would incorrectly change drowning, swimming, mining, and AI rules).
     */
    @Override
    public boolean move(LivingEntity entity, Vec3 movementVector, double gravity) {
        boolean isFalling = entity.getDeltaMovement().y <= 0.0D;
        double oldY = entity.getY();

        float slowDown = entity.isSprinting() ? 0.9F : 0.8F;
        float speed = 0.02F;
        float waterMovementEfficiency = (float) entity.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY);
        if (!entity.onGround()) {
            waterMovementEfficiency *= 0.5F;
        }
        if (waterMovementEfficiency > 0.0F) {
            slowDown += (0.54600006F - slowDown) * waterMovementEfficiency;
            speed += (entity.getSpeed() - speed) * waterMovementEfficiency;
        }
        if (entity.hasEffect(MobEffects.DOLPHINS_GRACE)) {
            slowDown = 0.96F;
        }

        speed *= (float) entity.getAttributeValue(NeoForgeMod.SWIM_SPEED);
        entity.moveRelative(speed, movementVector);
        entity.move(MoverType.SELF, entity.getDeltaMovement());

        Vec3 movement = entity.getDeltaMovement();
        if (entity.horizontalCollision && entity.onClimbable()) {
            movement = new Vec3(movement.x, 0.2D, movement.z);
        }
        movement = movement.multiply(slowDown, 0.8F, slowDown);
        entity.setDeltaMovement(entity.getFluidFallingAdjustedMovement(gravity, isFalling, movement));

        movement = entity.getDeltaMovement();
        if (entity.horizontalCollision
            && entity.isFree(movement.x, movement.y + 0.6F - entity.getY() + oldY, movement.z)) {
            entity.setDeltaMovement(movement.x, 0.3F, movement.z);
        }
        return true;
    }
    //?}

    //? if <1.21.9 {
    @Override
    public void initializeClient(Consumer<IClientFluidTypeExtensions> consumer)
    {
        consumer.accept(new IClientFluidTypeExtensions() {
           ResourceLocation UNDERWATER_LOCATION =
               ResourceLocation.withDefaultNamespace("textures/misc/underwater.png");

            @Override
            public ResourceLocation getStillTexture() {
                return getStillTextureLocation();
            }

            @Override
            public ResourceLocation getFlowingTexture() {
                return getFlowTextureLocation();
            }

            @Override
            public @Nullable ResourceLocation getOverlayTexture() {
                // This texture replaces side faces when a fluid touches a block. Using the vanilla water
                // overlay here turns every BuildCraft fluid side into a white/grey water-overlay quad.
                return null;
            }

            @Override
            public ResourceLocation getRenderOverlayTexture(Minecraft mc)
            {
                return UNDERWATER_LOCATION;
            }

            @Override
            public boolean renderFluid(net.minecraft.world.level.material.FluidState state,
                    net.minecraft.world.level.BlockAndTintGetter level, net.minecraft.core.BlockPos pos,
                    com.mojang.blaze3d.vertex.VertexConsumer consumer,
                    net.minecraft.world.level.block.state.BlockState blockState) {
                if (!BCFluidType.this.isLighterThanAir()) return false;
                var sprites = Minecraft.getInstance().getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS);
                buildcraft.lib.client.render.fluid.RisingGasRenderer.render(level, pos, consumer, state,
                    sprites.apply(getStillTextureLocation()), sprites.apply(getFlowTextureLocation()), tintColor);
                return true;
            }

            @Override
            public int getTintColor() {
                return tintColor;
            }

            @Override
            public @NotNull Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level,
                    int renderDistance, float darkenWorldAmount, Vector3f fluidFogColor) {
                return new Vector3f(
                    BCFluidFog.channel(getFogColor(), 16),
                    BCFluidFog.channel(getFogColor(), 8),
                    BCFluidFog.channel(getFogColor(), 0));
            }

            @Override
            public void modifyFogRender(Camera camera, net.minecraft.client.renderer.FogRenderer.FogMode mode,
                    float renderDistance, float partialTick, float nearDistance, float farDistance,
                    com.mojang.blaze3d.shaders.FogShape shape) {
                com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(0.0F);
                com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(getFogDistance());
            }




        });
    }
    //?}



}
