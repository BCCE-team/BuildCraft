package buildcraft.energy.event;

import java.time.Month;
import java.time.MonthDay;
import java.util.Arrays;
import java.util.List;

/** Process-local holiday calendar. A BCCE restart applies a changed calendar or setting. */
public enum ChristmasMode {
    SEASONAL("24_dec-7_jan"),
    DISABLED("disabled"),
    ALWAYS("always");

    private static final MonthDay START = MonthDay.of(Month.DECEMBER, 24);
    private static final MonthDay END = MonthDay.of(Month.JANUARY, 7);
    private static final MonthDay STARTUP_DATE = MonthDay.now();
    // Fluid properties can be read on render and worldgen threads. The default is
    // usable even before module config registration; lifecycle refreshes publish a new snapshot.
    private static volatile boolean active = SEASONAL.isActiveOn(STARTUP_DATE);

    private final String id;

    ChristmasMode(String id) { this.id = id; }

    public String id() { return id; }

    public boolean isActiveOn(MonthDay date) {
        return switch (this) {
            case SEASONAL -> !date.isBefore(START) || !date.isAfter(END);
            case DISABLED -> false;
            case ALWAYS -> true;
        };
    }

    static List<String> ids() {
        return Arrays.stream(values()).map(ChristmasMode::id).toList();
    }

    static void apply(String id) {
        for (ChristmasMode mode : values()) {
            if (mode.id.equals(id)) {
                active = mode.isActiveOn(STARTUP_DATE);
                return;
            }
        }
        throw new IllegalArgumentException("Invalid Christmas mode: " + id);
    }

    public static boolean isActive() { return active; }
}
