package com.tiendao.core;

import com.tiendao.Cultivation;
import com.tiendao.SpiritRoot;
import net.minecraft.nbt.CompoundTag;

/**
 * Read-only snapshot of player cultivation data aligned with Alpha 0.4 PlayerPersisted NBT.
 * Does not mutate or remove any legacy NBT keys.
 */
public record PlayerCultivationSnapshot(
        int realm,
        int maxRealmCap,
        int tier,
        int qi,
        int energy,
        int abilities,
        String spiritRootId,
        boolean rootInitialized,
        boolean weak,
        boolean tribulationActive,
        int backlashTicks,
        int bonusBreakthroughQi
) {
    private static final String KEY_QI = "tiendao_qi";
    private static final String KEY_TIER = "tiendao_tier";
    private static final String KEY_REALM = "tiendao_realm";
    private static final String KEY_ENERGY = "tiendao_energy";
    private static final String KEY_ABILITIES = "tiendao_abilities";
    private static final String KEY_WEAK = "tiendao_weak";
    private static final String KEY_ROOT_ID = "tiendao_spirit_root";
    private static final String KEY_ROOT_INIT = "tiendao_root_initialized";
    private static final String KEY_BACKLASH = "tiendao_backlash_ticks";
    private static final String KEY_BT_BONUS_QI = "tiendao_bt_bonus_qi";
    private static final String KEY_TRIB_ACTIVE = "tiendao_trib_active";

    public static PlayerCultivationSnapshot empty() {
        return new PlayerCultivationSnapshot(
                0,
                Cultivation.MAX_REALM,
                1,
                0,
                0,
                0,
                SpiritRoot.EARTH.name(),
                false,
                false,
                false,
                0,
                0
        );
    }

    public static PlayerCultivationSnapshot fromPlayerPersisted(CompoundTag persisted) {
        if (persisted == null || persisted.isEmpty()) {
            return empty();
        }
        int realm = Math.max(0, persisted.getIntOr(KEY_REALM, 0));
        int maxRealmCap = Cultivation.MAX_REALM;
        int tier = Math.max(1, persisted.getIntOr(KEY_TIER, 1));
        int qi = Math.max(0, persisted.getIntOr(KEY_QI, 0));
        int energy = Math.max(0, persisted.getIntOr(KEY_ENERGY, 0));
        int abilities = persisted.getIntOr(KEY_ABILITIES, 0);
        String rootId = persisted.getStringOr(KEY_ROOT_ID, SpiritRoot.EARTH.name());
        boolean rootInit = persisted.getBooleanOr(KEY_ROOT_INIT, false);
        boolean weak = persisted.getBooleanOr(KEY_WEAK, false);
        boolean tribActive = persisted.getBooleanOr(KEY_TRIB_ACTIVE, false);
        int backlash = Math.max(0, persisted.getIntOr(KEY_BACKLASH, 0));
        int bonusQi = Math.max(0, persisted.getIntOr(KEY_BT_BONUS_QI, 0));

        return new PlayerCultivationSnapshot(
                realm,
                maxRealmCap,
                tier,
                qi,
                energy,
                abilities,
                rootId,
                rootInit,
                weak,
                tribActive,
                backlash,
                bonusQi
        );
    }
}
