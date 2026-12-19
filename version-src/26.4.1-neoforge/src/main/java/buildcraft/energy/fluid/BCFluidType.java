package buildcraft.energy.fluid;

import buildcraft.energy.event.ChristmasPetroleum;

import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForgeMod;

public final class BCFluidType {


    //store fluid type, but no temperature
    private final int density, viscosity, temperature;
    private final Identifier stillTexture;
    private final Identifier flowTexture;
    private final int tintColor;
    private final int fogColor;
    private final float fogDistance;
    private ChristmasPetroleum.Palette christmasPalette;
    private int christmasHeat;

    public BCFluidType(int density, int viscosity, int temperature, Identifier stillTexture, Identifier flowTexture,
            int tintColor, int fogColor, float fogDistance) {
        this.density = density;
        this.viscosity = viscosity;
        this.temperature = temperature;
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
        return density < 0 && christmasActive();
    }

    private boolean christmasActive() {
        return ChristmasPetroleum.active(christmasPalette);
    }

    public int getDensity() {
        return ChristmasPetroleum.density(christmasPalette, density);
    }


    public int getViscosity() { return viscosity; }
    public int getTemperature() { return temperature; }
    public boolean isLighterThanAir() { return getDensity() < 0; }

    private Identifier holidayTexture(Identifier texture) {
        if (!christmasActive()) return texture;
        String path = buildcraft.energy.client.ChristmasFluidSprites.path(texture.getPath());
        return Identifier.fromNamespaceAndPath(texture.getNamespace(), path);
    }

    public Identifier getStillTextureLocation() {
        return holidayTexture(stillTexture);
    }

    public Identifier getFlowTextureLocation() {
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

    /**
     * NeoForge 26.x no longer gives non-waterlike custom fluids the vanilla water travel fallback.
     * BuildCraft fluids historically used that fallback, while sticky oil applies its additional slowdown
     * through {@link BCLiquidBlock#entityInside}. Reproduce the vanilla water-travel step here without
     * marking oil as water-like (which would incorrectly change drowning, swimming, mining, and AI rules).
     */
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




}
