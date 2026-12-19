/* BuildCraft Community Edition, MPL-2.0. */
package buildcraft.lib.fluid;

import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/** Internal mB and physical properties after removal of NeoForge FluidType. */
public final class FluidPhysics264 {
    public static final int BUCKET_VOLUME = 1000;
    private FluidPhysics264() {}
    public static int density(Fluid fluid) {
        if (fluid instanceof BCFluid bc) return bc.bcPhysics().getDensity();
        if (fluid == Fluids.EMPTY || fluid == null) return 0;
        return fluid == Fluids.LAVA ? 3000 : 1000;
    }
    public static int viscosity(Fluid fluid) {
        if (fluid instanceof BCFluid bc) return bc.bcPhysics().getViscosity();
        return fluid == Fluids.LAVA ? 6000 : 1000;
    }
    public static int temperature(Fluid fluid) {
        if (fluid instanceof BCFluid bc) return bc.bcPhysics().getTemperature();
        return fluid == Fluids.LAVA ? 1300 : 300;
    }
    public static boolean isLighterThanAir(Fluid fluid) { return density(fluid) < 0; }
}
