package com.tiendao.core;

import com.tiendao.Cultivation;
import com.tiendao.SpiritRoot;
import net.minecraft.nbt.CompoundTag;

/**
 * Mob-specific cultivation data with strict state normalization,
 * finite double sanitization, data_version hook, and future-version write protection.
 */
public record MobCultivationData(
        int dataVersion,
        CultivationState state,
        boolean canCultivate,
        int realm,
        int realmCap,
        int tier,
        long spiritualQi,
        String spiritRootId,
        boolean rootInitialized,
        MobClassification classification,
        double potential,
        double talent,
        double cultivationProgress,
        long lifespanTicks,
        boolean futureVersionLocked
) {
    public static final int CURRENT_DATA_VERSION = 1;

    private static final String KEY_DATA_VERSION = "data_version";
    private static final String KEY_STATE = "state";
    private static final String KEY_CAN_CULTIVATE = "can_cultivate";
    private static final String KEY_REALM = "realm";
    private static final String KEY_REALM_CAP = "realm_cap";
    private static final String KEY_TIER = "tier";
    private static final String KEY_SPIRITUAL_QI = "spiritual_qi";
    private static final String KEY_ROOT_ID = "spirit_root";
    private static final String KEY_ROOT_INIT = "root_initialized";
    private static final String KEY_CLASS = "classification";
    private static final String KEY_POTENTIAL = "potential";
    private static final String KEY_TALENT = "talent";
    private static final String KEY_PROGRESS = "cultivation_progress";
    private static final String KEY_LIFESPAN = "lifespan_ticks";

    public enum CultivationState {
        UNINITIALIZED,
        NON_CULTIVATING,
        CAPPED
    }

    public enum MobClassification {
        NORMAL,
        SPIRIT_BEAST,
        FIEND_BEAST,
        ANCIENT_BEING
    }

    public record LoadResult(
            MobCultivationData data,
            boolean futureVersionDetected,
            int rawDataVersion
    ) {}

    public static MobCultivationData empty() {
        return new MobCultivationData(
                CURRENT_DATA_VERSION,
                CultivationState.UNINITIALIZED,
                false,
                0,
                0,
                1,
                0L,
                SpiritRoot.EARTH.name(),
                false,
                MobClassification.NORMAL,
                0.0,
                0.0,
                0.0,
                0L,
                false
        );
    }

    public static MobCultivationData nonCultivating() {
        return new MobCultivationData(
                CURRENT_DATA_VERSION,
                CultivationState.NON_CULTIVATING,
                false,
                0,
                0,
                1,
                0L,
                SpiritRoot.EARTH.name(),
                true,
                MobClassification.NORMAL,
                0.0,
                0.0,
                0.0,
                0L,
                false
        );
    }

    private static double sanitizeFinite(double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            return 0.0;
        }
        return value;
    }

    private static MobCultivationData normalize(
            int rawDataVersion,
            CultivationState rawState,
            boolean rawCanCultivate,
            int rawRealm,
            int rawRealmCap,
            int rawTier,
            long rawSpiritualQi,
            String rawSpiritRootId,
            boolean rawRootInitialized,
            MobClassification rawClassification,
            double rawPotential,
            double rawTalent,
            double rawCultivationProgress,
            long rawLifespanTicks
    ) {
        int version = rawDataVersion > 0 ? rawDataVersion : CURRENT_DATA_VERSION;
        boolean futureLocked = version > CURRENT_DATA_VERSION;
        int maxRealm = Math.max(0, Cultivation.MAX_REALM);
        int realm = Math.max(0, Math.min(maxRealm, rawRealm));
        int tier = Math.max(1, Math.min(9, rawTier));
        long spiritualQi = Math.max(0L, rawSpiritualQi);
        String rootId = (rawSpiritRootId == null || rawSpiritRootId.isBlank())
                ? SpiritRoot.EARTH.name()
                : rawSpiritRootId;
        MobClassification classification = rawClassification != null
                ? rawClassification
                : MobClassification.NORMAL;

        double potential = sanitizeFinite(rawPotential);
        double talent = sanitizeFinite(rawTalent);
        double progress = sanitizeFinite(rawCultivationProgress);
        long lifespan = Math.max(0L, rawLifespanTicks);

        boolean rootInit = rawRootInitialized;
        boolean canCultivate = rawCanCultivate;
        int realmCap = rawRealmCap;
        CultivationState state;

        if (!rootInit) {
            state = CultivationState.UNINITIALIZED;
            canCultivate = false;
            realmCap = 0;
        } else if (rawState == CultivationState.NON_CULTIVATING) {
            state = CultivationState.NON_CULTIVATING;
            canCultivate = false;
            realmCap = 0;
        } else if (rawState == CultivationState.CAPPED) {
            if (canCultivate && realmCap >= 1 && realmCap <= maxRealm && maxRealm >= 1) {
                state = CultivationState.CAPPED;
                canCultivate = true;
            } else {
                state = CultivationState.NON_CULTIVATING;
                canCultivate = false;
                realmCap = 0;
            }
        } else {
            if (canCultivate && realmCap >= 1 && realmCap <= maxRealm && maxRealm >= 1) {
                state = CultivationState.CAPPED;
                canCultivate = true;
            } else {
                state = CultivationState.NON_CULTIVATING;
                canCultivate = false;
                realmCap = 0;
            }
        }

        return new MobCultivationData(
                version,
                state,
                canCultivate,
                realm,
                realmCap,
                tier,
                spiritualQi,
                rootId,
                rootInit,
                classification,
                potential,
                talent,
                progress,
                lifespan,
                futureLocked
        );
    }

    /**
     * Writes normalized data into out. Returns false and leaves out untouched if out
     * already contains a newer data_version than CURRENT_DATA_VERSION or this instance is locked.
     */
    public boolean saveIfCompatible(CompoundTag out) {
        if (out == null) {
            return false;
        }
        int existingVersion = out.contains(KEY_DATA_VERSION)
                ? out.getIntOr(KEY_DATA_VERSION, CURRENT_DATA_VERSION)
                : CURRENT_DATA_VERSION;
        if (existingVersion > CURRENT_DATA_VERSION || futureVersionLocked || dataVersion > CURRENT_DATA_VERSION) {
            return false;
        }

        MobCultivationData normalized = normalize(
                CURRENT_DATA_VERSION,
                state,
                canCultivate,
                realm,
                realmCap,
                tier,
                spiritualQi,
                spiritRootId,
                rootInitialized,
                classification,
                potential,
                talent,
                cultivationProgress,
                lifespanTicks
        );

        out.putInt(KEY_DATA_VERSION, normalized.dataVersion);
        out.putString(KEY_STATE, normalized.state.name());
        out.putBoolean(KEY_CAN_CULTIVATE, normalized.canCultivate);
        out.putInt(KEY_REALM, normalized.realm);
        out.putInt(KEY_REALM_CAP, normalized.realmCap);
        out.putInt(KEY_TIER, normalized.tier);
        out.putLong(KEY_SPIRITUAL_QI, normalized.spiritualQi);
        out.putString(KEY_ROOT_ID, normalized.spiritRootId);
        out.putBoolean(KEY_ROOT_INIT, normalized.rootInitialized);
        out.putString(KEY_CLASS, normalized.classification.name());
        out.putDouble(KEY_POTENTIAL, normalized.potential);
        out.putDouble(KEY_TALENT, normalized.talent);
        out.putDouble(KEY_PROGRESS, normalized.cultivationProgress);
        out.putLong(KEY_LIFESPAN, normalized.lifespanTicks);
        return true;
    }

    public CompoundTag save(CompoundTag out) {
        CompoundTag tag = out != null ? out : new CompoundTag();
        saveIfCompatible(tag);
        return tag;
    }

    public static LoadResult loadResult(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return new LoadResult(empty(), false, CURRENT_DATA_VERSION);
        }
        int rawVersion = tag.getIntOr(KEY_DATA_VERSION, CURRENT_DATA_VERSION);
        boolean futureDetected = rawVersion > CURRENT_DATA_VERSION;

        int realm = tag.getIntOr(KEY_REALM, 0);
        int rawCap = tag.getIntOr(KEY_REALM_CAP, 0);
        int tier = tag.getIntOr(KEY_TIER, 1);
        long spiritualQi = tag.getLongOr(KEY_SPIRITUAL_QI, 0L);
        String rootId = tag.getStringOr(KEY_ROOT_ID, SpiritRoot.EARTH.name());
        boolean rootInit = tag.getBooleanOr(KEY_ROOT_INIT, false);
        boolean canCultivate = tag.getBooleanOr(KEY_CAN_CULTIVATE, false);

        CultivationState state = null;
        String rawState = tag.getStringOr(KEY_STATE, "");
        if (!rawState.isEmpty()) {
            try {
                state = CultivationState.valueOf(rawState);
            } catch (IllegalArgumentException ignored) {
                state = null;
            }
        }

        MobClassification classification = MobClassification.NORMAL;
        String rawClass = tag.getStringOr(KEY_CLASS, MobClassification.NORMAL.name());
        try {
            classification = MobClassification.valueOf(rawClass);
        } catch (IllegalArgumentException ignored) {
            classification = MobClassification.NORMAL;
        }

        double potential = tag.getDoubleOr(KEY_POTENTIAL, 0.0);
        double talent = tag.getDoubleOr(KEY_TALENT, 0.0);
        double progress = tag.getDoubleOr(KEY_PROGRESS, 0.0);
        long lifespan = tag.getLongOr(KEY_LIFESPAN, 0L);

        MobCultivationData normalized = normalize(
                rawVersion,
                state,
                canCultivate,
                realm,
                rawCap,
                tier,
                spiritualQi,
                rootId,
                rootInit,
                classification,
                potential,
                talent,
                progress,
                lifespan
        );
        return new LoadResult(normalized, futureDetected, rawVersion);
    }

    public static MobCultivationData load(CompoundTag tag) {
        return loadResult(tag).data();
    }
}
