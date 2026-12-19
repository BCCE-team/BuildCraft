package buildcraft.energy.client.gui;

import buildcraft.lib.BCLibConfig;
import buildcraft.lib.internal.mj.MjFormatting;
import net.minecraft.network.chat.Component;

/** Tooltips for physical converter buffers use their own energy unit. */
final class ConverterGaugeText {
    private ConverterGaugeText() {}

    static Component mj(long stored, long capacity) {
        if (BCLibConfig.hidePowerValues) {
            return Component.translatable("buildcraft.value.hidden");
        }
        return Component.literal(MjFormatting.formatMicroMj(stored) + " MJ / "
            + MjFormatting.formatMicroMj(capacity) + " MJ");
    }
}
