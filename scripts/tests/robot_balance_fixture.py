"""Default-balance API double for isolated robot JVM fixtures.

Real INI and registry behavior is covered by test_balance_integration.
The internal robotics charge unit is one hundredth of an MJ.
"""

BALANCE_PATH = 'buildcraft/lib/balance/BalanceConfig.java'
BALANCE_STUB = r'''package buildcraft.lib.balance;
public final class BalanceConfig {
    public static double robot(String id, String key, double fallback) { return fallback; }
    public static int robotInt(String id, String key, int fallback) { return fallback; }
    public static int robotCost(String key, int units) { return units; }
    public static int robotCapacity() { return 100000; }
    public static int robotSafetyEnergy() { return 20000; }
    public static double robotRangeSquared(String id, String key, double fallback) { return fallback * fallback; }
    public static double robotMovementSpeed(String board) { return .15; }
    public static int robotMovementCost(String board) { return 3; }
    public static int robotBreakCost(String board) { return 8; }
    public static int robotReturnReserve() { return 2000; }
    public static int robotRechargeMargin(int capacity) { return Math.min(capacity / 20, 500); }
    public static long robotChargeRate() { return 20_000_000L; }
    public static boolean robotPanelEnabled() { return true; }
    public static String boardKey(String id) {
        if (id == null) return "empty";
        int colon=id.lastIndexOf(':');
        if (colon >= 0 && !id.substring(0,colon).equals("buildcraft")) return id;
        String raw=id.substring(colon+1);
        if (raw.startsWith("boardRobot")) raw=raw.substring("boardRobot".length());
        StringBuilder key=new StringBuilder();
        for (int i=0;i<raw.length();i++) {
            char c=raw.charAt(i);
            if (Character.isUpperCase(c)&&i>0&&Character.isLowerCase(raw.charAt(i-1))) key.append('_');
            key.append(Character.toLowerCase(c));
        }
        return key.toString();
    }
}
'''
