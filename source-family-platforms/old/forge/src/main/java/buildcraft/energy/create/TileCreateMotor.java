package buildcraft.energy.create;

import buildcraft.api.v2.energy.MjPort;
import buildcraft.api.v2.energy.MjPortDescriptor;
import buildcraft.api.v2.energy.MjPortRole;
import buildcraft.api.v2.machine.HeatPort;
import buildcraft.api.v2.machine.HeatPortProvider;
import buildcraft.api.v2.energy.MjAmount;
import net.minecraft.resources.ResourceLocation;
import java.util.Set;
import buildcraft.api.v2.energy.MjPortProvider;
import buildcraft.lib.engine.ClientEngineStroke;
import buildcraft.lib.internal.mj.MjBattery;
import buildcraft.lib.internal.mj.MjBatteryReceiver;
import buildcraft.lib.internal.mj.MjCapabilities;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

public final class TileCreateMotor extends GeneratingKineticBlockEntity
    implements MjPortProvider, HeatPortProvider, CreateMotorTelemetry, CreateMotorRegistration.Visual {

    private final MjBattery battery = new MjBattery(MotorBalance.BUFFER);
    private final Input[] inputs = new Input[7];
    private int targetRpm = MotorBalance.DEFAULT_RPM;
    private boolean reverse;
    // Signed generated speed in world-axis convention. Only ever set on a paid tick.
    private float generated;
    private ClientEngineStroke piston;
    private int heat = MotorHeat.COLD;
    private final HeatPort nativeHeatPort = new MotorHeatPort(this);
    private long lastSyncedMj = -1;
    private int lastSyncedHeat = MotorHeat.COLD;

    public TileCreateMotor(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    private Direction facing() { return getBlockState().getValue(BlockCreateMotor.FACING); }
    public int targetRpm() { return targetRpm; }
    @Override public int signedRpm() { return reverse ? -targetRpm : targetRpm; }
    @Override public long storedMj() { return battery.getStored(); }
    @Override public float generatedRpm() { return generated * facing().getAxisDirection().getStep(); }
    @Override public double heatCelsius() { return MotorHeat.toCelsius(heat); }
    @Override public Optional<HeatPort> heatPort(Direction side) { return Optional.of(nativeHeatPort); }

    public void changeSetting(boolean changeDirection) {
        if (changeDirection) reverse = !reverse;
        else targetRpm = MotorBalance.nextRpm(targetRpm);
        setChanged();
        sendData();
    }

    @Override public float getGeneratedSpeed() { return generated; }

    @Override public float calculateAddedStressCapacity() {
        return lastCapacityProvided = generated == 0 ? 0 : MotorBalance.STRESS_PER_RPM;
    }
    @Override public float calculateStressApplied() { return lastStressApplied = 0; }

    @Override public void tick() {
        super.tick();
        if (level == null || isRemoved()) return;
        if (level.isClientSide) {
            float rpm = getSpeed() * facing().getAxisDirection().getStep();
            if (piston == null) piston = new ClientEngineStroke();
            piston.tick(MotorBalance.pistonStep(rpm));
            return;
        }

        float desired = convertToDirection(signedRpm(), facing());
        // Never start against an externally driven shaft in the opposite direction.
        boolean conflicting = hasSource() && getTheoreticalSpeed() != 0
            && Math.signum(desired) != Math.signum(getTheoreticalSpeed());
        boolean enabled = level.hasNeighborSignal(worldPosition) && !conflicting;
        boolean running = generated != 0 && generated == desired;
        float next = 0;
        if (MotorBalance.canRun(battery.getStored(), targetRpm, running, enabled)
            && battery.extractPower(MotorBalance.cost(targetRpm))) {
            next = desired;
            setChanged();
        }
        applyGeneration(next);
        int nextHeat = MotorHeat.tick(heat, next != 0, level.getGameTime());
        if (nextHeat != heat) {
            heat = nextHeat;
            setChanged();
        }
        if (level.getGameTime() % 10 == 0 && (lastSyncedMj != battery.getStored() || lastSyncedHeat != heat)) {
            lastSyncedMj = battery.getStored();
            lastSyncedHeat = heat;
            sendData();
        }
    }

    void stopForRotation() { applyGeneration(0); }

    private void applyGeneration(float next) {
        if (generated == next && (hasSource() || getTheoreticalSpeed() == next)) return;
        generated = next;
        updateGeneratedRotation();
        setChanged();
    }

    @Override public void onChunkUnloaded() {
        // Remove capacity before Create accounts for this source as an unloaded network member.
        if (level != null && !level.isClientSide && generated != 0) applyGeneration(0);
        super.onChunkUnloaded();
    }

    @Override public float pistonOffset(float partialTick) {
        return piston == null ? 0 : piston.offset(partialTick);
    }

    @Override public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        super.addToGoggleTooltip(tooltip, sneaking);
        tooltip.add(Component.translatable("buildcraftenergy.create_motor.setting", signedRpm(),
            MotorBalance.cost(targetRpm) / MotorBalance.MICRO, storedMj() / (double)MotorBalance.MICRO));
        return true;
    }

    private boolean inputAllowed(Direction side) { return inputs != null && !isRemoved() && (side == null || side != facing()); }
    private Input input(Direction side) {
        int i = side == null ? 6 : side.ordinal();
        if (inputs[i] == null) inputs[i] = new Input(side);
        return inputs[i];
    }

    private final class Input extends MjBatteryReceiver {
        final Direction side;
        final LazyOptional<Input> capability = LazyOptional.of(() -> this);
        boolean valid = true;
        Input(Direction side) { super(TileCreateMotor.this.battery); this.side = side; }
        @Override public boolean canInsert() { return valid && inputAllowed(side); }
        @Override public long getPowerRequested() { return canInsert() ? super.getPowerRequested() : 0; }
        @Override public long receivePower(long offered, FluidAction action) {
            if (!canInsert() || level == null || level.isClientSide || offered <= 0) return offered;
            long remainder = super.receivePower(offered, action);
            if (action == FluidAction.EXECUTE && remainder != offered) setChanged();
            return remainder;
        }
    }

    @Override public Optional<MjPort> mjPort(Direction side) {
        return inputAllowed(side) ? Optional.of(input(side)) : Optional.empty();
    }
    @Override public Optional<MjPortDescriptor> mjPortDescriptor(Direction side) {
        return inputAllowed(side) ? Optional.of(new MjPortDescriptor(new ResourceLocation("buildcraft", "mj"),
            Set.of(MjPortRole.CONSUMER, MjPortRole.CONNECTOR, MjPortRole.READABLE),
            MjAmount.ofMicro(MotorBalance.BUFFER), MjAmount.ZERO)) : Optional.empty();
    }
    @Override public <T> @NotNull LazyOptional<T> getCapability(@NotNull Capability<T> cap, Direction side) {
        if (cap == MjCapabilities.CAP_CONNECTOR || cap == MjCapabilities.CAP_RECEIVER || cap == MjCapabilities.CAP_READABLE)
            return inputAllowed(side) ? input(side).capability.cast() : LazyOptional.empty();
        return super.getCapability(cap, side);
    }
    @Override public void invalidateCaps() {
        super.invalidateCaps();
        clearInputs();
    }

    private void clearInputs() {
        if (inputs == null) return;
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] != null) {
                Input old = inputs[i];
                inputs[i] = null;
                old.valid = false;
                old.capability.invalidate();
            }
        }
    }

    @Override public void setBlockState(BlockState state) {
        boolean rotated = getBlockState().getValue(BlockCreateMotor.FACING) != state.getValue(BlockCreateMotor.FACING);
        super.setBlockState(state);
        if (rotated) clearInputs();
    }

    @Override protected void write(CompoundTag tag, boolean clientPacket) {
        super.write(tag, clientPacket);
        tag.putLong("MotorMJ", battery.getStored());
        tag.putInt("MotorRPM", targetRpm);
        tag.putBoolean("MotorReverse", reverse);
        tag.putFloat("MotorGenerated", generated);
        tag.putDouble("MotorHeat", heatCelsius());
    }
    @Override protected void read(CompoundTag tag, boolean clientPacket) {
        super.read(tag, clientPacket);
        CompoundTag mj = new CompoundTag();
        mj.putLong("stored", Math.max(0, Math.min(MotorBalance.BUFFER, tag.getLong("MotorMJ"))));
        battery.deserializeNBT(mj);
        targetRpm = MotorBalance.validRpm(tag.getInt("MotorRPM"));
        reverse = tag.getBoolean("MotorReverse");
        float saved = tag.getFloat("MotorGenerated");
        generated = Math.abs(saved) == targetRpm ? saved : 0;
        heat = MotorHeat.fromCelsius(tag.getDouble("MotorHeat"));
    }
}
