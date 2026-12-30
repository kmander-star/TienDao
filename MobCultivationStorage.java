package com.tiendao.world;

import com.tiendao.core.MobCultivationData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Mob;

/**
 * Stores mob cultivation data under a dedicated persistentData key,
 * isolated from player PERSISTED_NBT_TAG and legacy entries.
 */
public final class MobCultivationStorage {
    public static final String STORAGE_KEY = "tiendao_mob_cultivation";
    public static final String LAST_EVAL_TICK_KEY = "tiendao_last_eval_tick";

    private MobCultivationStorage() {}

    public static MobCultivationData getOrDefault(Mob mob) {
        if (mob == null) {
            return MobCultivationData.empty();
        }
        CompoundTag persistent = mob.getPersistentData();
        if (!persistent.contains(STORAGE_KEY)) {
            return MobCultivationData.empty();
        }
        CompoundTag tag = persistent.getCompoundOrEmpty(STORAGE_KEY);
        return MobCultivationData.load(tag);
    }

    public static boolean set(Mob mob, MobCultivationData data) {
        if (mob == null || data == null) {
            return false;
        }
        CompoundTag persistent = mob.getPersistentData();
        CompoundTag existing = persistent.contains(STORAGE_KEY)
                ? persistent.getCompoundOrEmpty(STORAGE_KEY)
                : new CompoundTag();
        if (!data.saveIfCompatible(existing)) {
            return false;
        }
        persistent.put(STORAGE_KEY, existing);
        return true;
    }

    public static long getLastEvalTick(Mob mob) {
        if (mob == null) {
            return 0L;
        }
        return mob.getPersistentData().getLongOr(LAST_EVAL_TICK_KEY, 0L);
    }

    public static void setLastEvalTick(Mob mob, long gameTime) {
        if (mob == null) {
            return;
        }
        mob.getPersistentData().putLong(LAST_EVAL_TICK_KEY, gameTime);
    }
}
