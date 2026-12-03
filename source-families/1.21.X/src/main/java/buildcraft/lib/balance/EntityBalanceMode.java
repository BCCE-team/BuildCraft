package buildcraft.lib.balance;

/** Selects the Builder entity-energy contract implemented by this source view. */
final class EntityBalanceMode {
    private EntityBalanceMode() {}

    static boolean usesActionEnergy() {
        return false;
    }
}
