package com.tiendao;

import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side cultivation engine for Alpha 0.4:
 * - Spirit Roots (Linh Căn) with persistent roll and Reincarnation (Luân Hồi) on death.
 * - Realm-specific abilities (Trúc Cơ, Kim Đan, Nguyên Anh).
 * - Breakthrough confirmation, failure tribulation/backlash, and Kim Đan -> Nguyên Anh Heavenly Tribulation.
 */
public final class Cultivation {
    // Ability bitflags
    public static final int FLY = 1;
    public static final int GUARD = 2;
    public static final int POWER = 4;
    public static final int DASH = 8;
    public static final int WEAK_FLAG = 16;
    public static final int PRESSURE = 32;      // Kim Đan: Linh áp
    public static final int BURST = 64;         // Kim Đan: Kim Đan bộc phát
    public static final int SENSE = 128;        // Nguyên Anh: Thần thức
    public static final int TRIB_FLAG = 256;    // Currently undergoing Heavenly Tribulation

    public static final int MAX_REALM = 3; // 0: Luyện Khí, 1: Trúc Cơ, 2: Kim Đan, 3: Nguyên Anh

    // NBT keys inside PlayerPersisted
    private static final String QI = "tiendao_qi";
    private static final String TIER = "tiendao_tier";
    private static final String REALM = "tiendao_realm";
    private static final String MEDITATION = "tiendao_meditation_ticks";
    private static final String ENERGY = "tiendao_energy";
    private static final String ABILITIES = "tiendao_abilities";
    private static final String WEAK = "tiendao_weak";
    private static final String PAUSE = "tiendao_regen_pause";
    private static final String FLIGHT = "tiendao_flight_granted";
    private static final String SOFT_FALL = "tiendao_soft_fall";

    private static final String ROOT_ID = "tiendao_spirit_root";
    private static final String ROOT_INIT = "tiendao_root_initialized";
    private static final String LAST_DEATH_TICK = "tiendao_last_death_tick";
    private static final String BACKLASH_TICKS = "tiendao_backlash_ticks";
    private static final String BREAKTHROUGH_CD = "tiendao_breakthrough_cd";
    private static final String BREAKTHROUGH_PENDING = "tiendao_bt_pending";
    private static final String BREAKTHROUGH_BONUS_QI = "tiendao_bt_bonus_qi";

    // Heavenly Tribulation (Kim Đan -> Nguyên Anh)
    private static final String TRIB_ACTIVE = "tiendao_trib_active";
    private static final String TRIB_TIMER = "tiendao_trib_timer";
    private static final String TRIB_WAVE = "tiendao_trib_wave";

    // Ability cooldowns (ticks)
    private static final String CD_BLINK = "tiendao_cd_blink";
    private static final String CD_REBIRTH = "tiendao_cd_rebirth";
    private static final String CD_BURST = "tiendao_cd_burst";

    private static final int[] MAX_ENERGY = {100, 500, 2000, 5000};
    private static final int[] REGEN = {2, 5, 20, 45};
    private static final int[] MEDITATION_GAIN = {1, 2, 5, 12};
    private static final String[] REALM_NAMES = {"Luyện Khí", "Trúc Cơ", "Kim Đan", "Nguyên Anh"};

    // Tiers 1-8 advance inside a realm; tier 9 is the breakthrough threshold (0 = max realm cap).
    private static final int[][] COSTS = {
            {150, 210, 290, 410, 560, 760, 1030, 1390, 6000},
            {1800, 2150, 2550, 3150, 3800, 4550, 5500, 6600, 9000},
            {9000, 11000, 13500, 16500, 20000, 24000, 29000, 35000, 48000},
            {52000, 60000, 69000, 79000, 90000, 102000, 116000, 132000, 0}
    };
    private static final double[][] HEALTH = {
            {0.0, 0.3, 0.7, 1.2, 1.8, 2.5, 3.3, 4.2, 5.2},
            {10.4, 11.2, 12.2, 13.6, 15.2, 17.0, 19.2, 21.8, 24.8},
            {49.6, 53, 57, 62, 67.5, 74, 81, 89, 98},
            {112, 120, 129, 139, 150, 162, 175, 190, 206}
    };
    private static final double[][] SPEED = {
            {0.0, 0.0002, 0.0004, 0.0007, 0.0010, 0.0013, 0.0017, 0.0021, 0.0025},
            {0.0050, 0.0054, 0.0059, 0.0065, 0.0072, 0.0080, 0.0089, 0.0099, 0.0110},
            {0.022, 0.023, 0.024, 0.0255, 0.027, 0.029, 0.031, 0.033, 0.036},
            {0.040, 0.042, 0.044, 0.046, 0.048, 0.050, 0.053, 0.056, 0.060}
    };
    private static final double[][] DAMAGE = {
            {0.0, 0.3, 0.6, 1.0, 1.5, 2.1, 2.8, 3.6, 4.5},
            {9.0, 9.8, 10.8, 12.2, 13.8, 15.6, 17.8, 20.4, 23.4},
            {46.8, 49, 52, 56, 60.5, 66, 72, 79, 87},
            {98, 106, 115, 125, 136, 148, 161, 175, 192}
    };

    private Cultivation() {}

    private static CompoundTag data(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        CompoundTag saved = root.getCompoundOrEmpty(ServerPlayer.PERSISTED_NBT_TAG);
        root.put(ServerPlayer.PERSISTED_NBT_TAG, saved);
        if (root.contains(TIER)) {
            if (!saved.contains(TIER)) {
                saved.putInt(QI, root.getIntOr(QI, 0));
                saved.putInt(TIER, root.getIntOr(TIER, 1));
                saved.putInt(REALM, root.getIntOr(REALM, 0));
            }
            root.remove(QI);
            root.remove(TIER);
            root.remove(REALM);
            root.remove(MEDITATION);
        }
        return saved;
    }

    public static void ensureInitialized(ServerPlayer player) {
        CompoundTag d = data(player);
        if (!d.getBooleanOr(ROOT_INIT, false)) {
            SpiritRoot rolled = SpiritRoot.rollRandom(player.getRandom());
            d.putString(ROOT_ID, rolled.name());
            d.putBoolean(ROOT_INIT, true);
            d.putInt(REALM, 0);
            d.putInt(TIER, 1);
            d.putInt(QI, 0);
            d.putInt(ENERGY, MAX_ENERGY[0]);
            player.displayClientMessage(Component.literal(
                    "§6[Tiên Đạo] §fNgươi bước vào con đường tu tiên, thức tỉnh §l"
                            + rolled.displayName() + "§r §7(" + rolled.category() + " · " + rolled.summary() + ")"), false);
            spawnBreakthroughEffects(player, 0, true);
            sync(player);
        }
    }

    /** Called on PlayerCloneEvent (respawn after death). Reincarnates cultivation & spirit root. */
    public static void handleRespawn(ServerPlayer newPlayer, ServerPlayer oldPlayer, boolean wasDeath) {
        CompoundTag newData = data(newPlayer);
        CompoundTag oldData = data(oldPlayer);
        newData.putAll(oldData);

        if (!wasDeath) {
            ensureInitialized(newPlayer);
            sync(newPlayer);
            return;
        }

        long gameTime = newPlayer.level().getGameTime();
        long lastDeath = newData.getLongOr(LAST_DEATH_TICK, -100L);
        if (gameTime - lastDeath < 20L) {
            sync(newPlayer);
            return;
        }
        newData.putLong(LAST_DEATH_TICK, gameTime);

        SpiritRoot newRoot = SpiritRoot.rollRandom(newPlayer.getRandom());
        newData.putString(ROOT_ID, newRoot.name());
        newData.putBoolean(ROOT_INIT, true);
        newData.putInt(REALM, 0);
        newData.putInt(TIER, 1);
        newData.putInt(QI, 0);
        newData.putInt(ENERGY, MAX_ENERGY[0]);
        newData.putInt(ABILITIES, 0);
        newData.putBoolean(WEAK, false);
        newData.putInt(PAUSE, 0);
        newData.putBoolean(FLIGHT, false);
        newData.putBoolean(SOFT_FALL, false);
        newData.putInt(BACKLASH_TICKS, 0);
        newData.putInt(BREAKTHROUGH_CD, 0);
        newData.putBoolean(BREAKTHROUGH_PENDING, false);
        newData.putInt(BREAKTHROUGH_BONUS_QI, 0);
        newData.putBoolean(TRIB_ACTIVE, false);
        newData.putInt(TRIB_TIMER, 0);
        newData.putInt(TRIB_WAVE, 0);
        newData.putInt(CD_BLINK, 0);
        newData.putInt(CD_REBIRTH, 0);
        newData.putInt(CD_BURST, 0);

        newPlayer.displayClientMessage(Component.literal(
                "§5[Luân Hồi] §dThân xác tiêu tán, tu vi quy về Luyện Khí tầng 1. "
                        + "Tái tạo linh căn: §l" + newRoot.displayName() + "§r §7(" + newRoot.summary() + ")"), false);
        sync(newPlayer);
    }

    private static SpiritRoot spiritRoot(CompoundTag d) {
        return SpiritRoot.fromId(d.getStringOr(ROOT_ID, SpiritRoot.EARTH.name()));
    }

    private static int realm(CompoundTag d) {
        return Math.max(0, Math.min(MAX_REALM, d.getIntOr(REALM, 0)));
    }

    private static int tier(CompoundTag d) {
        return Math.max(1, Math.min(9, d.getIntOr(TIER, 1)));
    }

    private static int energy(CompoundTag d) {
        int max = MAX_ENERGY[realm(d)];
        return Math.max(0, Math.min(max, d.getIntOr(ENERGY, max)));
    }

    private static boolean exempt(ServerPlayer player) {
        return player.isCreative() || player.isSpectator();
    }

    static void tick(ServerPlayer player) {
        if (exempt(player)) return;
        CompoundTag d = data(player);
        ensureInitialized(player);

        SpiritRoot root = spiritRoot(d);
        int realm = realm(d);
        int tier = tier(d);

        // Cooldowns & backlash
        int backlash = Math.max(0, d.getIntOr(BACKLASH_TICKS, 0) - 1);
        int btCd = Math.max(0, d.getIntOr(BREAKTHROUGH_CD, 0) - 1);
        int blinkCd = Math.max(0, d.getIntOr(CD_BLINK, 0) - 1);
        int rebirthCd = Math.max(0, d.getIntOr(CD_REBIRTH, 0) - 1);
        int burstCd = Math.max(0, d.getIntOr(CD_BURST, 0) - 1);
        d.putInt(BACKLASH_TICKS, backlash);
        d.putInt(BREAKTHROUGH_CD, btCd);
        d.putInt(CD_BLINK, blinkCd);
        d.putInt(CD_REBIRTH, rebirthCd);
        d.putInt(CD_BURST, burstCd);

        // Meditation & passive Qi
        int meditation = d.getIntOr(MEDITATION, 0);
        if (player.isCrouching() && !player.getAbilities().flying && !d.getBooleanOr(TRIB_ACTIVE, false)) {
            if (++meditation >= 20) {
                int gain = Math.max(1, (int) Math.round(MEDITATION_GAIN[realm] * root.cultivateSpeedMult()));
                d.putInt(QI, d.getIntOr(QI, 0) + gain);
                meditation = 0;
            }
        } else {
            meditation = 0;
            if (player.tickCount % 600 == 0) {
                int passive = Math.max(1, (int) Math.round(1 * root.qiGainMult()));
                d.putInt(QI, d.getIntOr(QI, 0) + passive);
            }
        }
        d.putInt(MEDITATION, meditation);

        // Advance tiers 1-8 automatically; tier 9 prompts breakthrough confirmation (or tribulation).
        advanceMinorTiers(player, d);

        // Handle active Heavenly Tribulation (Kim Đan -> Nguyên Anh)
        if (d.getBooleanOr(TRIB_ACTIVE, false)) {
            tickTribulation(player, d);
        }

        realm = realm(d);
        tier = tier(d);
        int max = MAX_ENERGY[realm];
        int energy = energy(d);
        int abilities = d.getIntOr(ABILITIES, 0);
        // Strip abilities above current realm
        if (realm < 1) abilities &= ~(FLY | GUARD | POWER | DASH);
        if (realm < 2) abilities &= ~(PRESSURE | BURST);
        if (realm < 3) abilities &= ~SENSE;

        boolean weak = realm > 0 && d.getBooleanOr(WEAK, false);
        int pause = Math.max(0, d.getIntOr(PAUSE, 0) - 1);

        if (player.tickCount % 20 == 0) {
            int drain = 0;
            if ((abilities & FLY) != 0 && player.getAbilities().flying) drain += (realm >= 3 ? 5 : 8);
            if ((abilities & DASH) != 0) drain += 3;
            if ((abilities & PRESSURE) != 0) drain += 12;
            if ((abilities & BURST) != 0) drain += 35;
            if ((abilities & SENSE) != 0) drain += 10;

            if (drain > 0) {
                energy = Math.max(0, energy - drain);
                pause = Math.max(pause, 40);
            } else if (pause == 0) {
                int regen = Math.max(1, (int) Math.round(REGEN[realm] * root.regenMult()));
                if (realm >= 2) regen = (int) Math.round(regen * 1.25); // Kim Đan ổn định
                energy = Math.min(max, energy + regen);
            }
        }

        if (realm > 0 && energy == 0 && !weak) {
            weak = true;
            abilities = 0;
            pause = 0;
            player.displayClientMessage(Component.literal("§cLinh khí cạn kiệt! Ngươi đã suy yếu."), false);
        } else if (weak && energy >= max / 5) {
            weak = false;
            player.displayClientMessage(Component.literal("§aLinh khí hồi phục, hết suy yếu."), false);
        }

        d.putInt(ENERGY, energy);
        d.putInt(ABILITIES, abilities);
        d.putBoolean(WEAK, weak);
        d.putInt(PAUSE, pause);

        // Realm 1+: Luyện Khí subtle perception pulse
        if (realm == 0 && player.tickCount % 80 == 0 && player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(),
                    6, 1.4, 0.6, 1.4, 0.01);
        }

        // Realm 2: Linh áp (Aura pressure weakens weaker nearby mobs)
        if (realm >= 2 && (abilities & PRESSURE) != 0 && !weak && player.tickCount % 30 == 0) {
            applyAuraPressure(player, realm == 3 ? 12.0 : 8.0);
        }

        // Realm 3: Thần thức (Sense nearby entities & highlight)
        if (realm >= 3 && (abilities & SENSE) != 0 && !weak && player.tickCount % 40 == 0) {
            applyDivineSense(player, 24.0);
        }

        updateFlight(player, d, (abilities & FLY) != 0 && !weak);
        if (d.getBooleanOr(SOFT_FALL, false) && (player.onGround() || player.isInWater())) {
            d.putBoolean(SOFT_FALL, false);
        }
        applyStats(player, realm, tier, root, (abilities & DASH) != 0, (abilities & BURST) != 0, weak, backlash > 0);

        if (player.tickCount % 10 == 0) sync(player);
        if (player.tickCount % 40 == 0) {
            int need = COSTS[realm][tier - 1];
            String progress;
            if (need == 0) {
                progress = "§6Đã đạt đỉnh Nguyên Anh";
            } else if (tier == 9) {
                int pct = computeBreakthroughChance(d);
                progress = "§eSẵn sàng đột phá (" + pct + "%)" + (d.getBooleanOr(BREAKTHROUGH_PENDING, false) ? " §c[Xác nhận lại]" : "");
            } else {
                progress = "Tu vi: " + d.getIntOr(QI, 0) + "/" + need;
            }
            player.displayClientMessage(Component.literal("§b[Tiên Đạo] §f" + realmName(realm, tier)
                    + " | " + progress + (player.isCrouching() ? " §a| Nhập định" : "")), true);
        }
    }

    private static void advanceMinorTiers(ServerPlayer player, CompoundTag d) {
        int qi = d.getIntOr(QI, 0);
        int realm = realm(d);
        int tier = tier(d);
        boolean changed = false;
        while (tier < 9) {
            int need = COSTS[realm][tier - 1];
            if (need == 0 || qi < need) break;
            qi -= need;
            tier++;
            changed = true;
            player.displayClientMessage(Component.literal("§dTu vi đột phá! §f" + realmName(realm, tier)), true);
            spawnBreakthroughEffects(player, realm, false);
        }
        if (changed) {
            d.putInt(QI, qi);
            d.putInt(TIER, tier);
        }
    }

    /** Returns breakthrough success probability in percent (0..100). */
    public static int computeBreakthroughChance(CompoundTag d) {
        int realm = realm(d);
        SpiritRoot root = spiritRoot(d);
        int bonusQi = d.getIntOr(BREAKTHROUGH_BONUS_QI, 0);
        int base;
        if (realm == 0) base = 100;       // Luyện Khí -> Trúc Cơ
        else if (realm == 1) base = 100;  // Trúc Cơ -> Kim Đan
        else if (realm == 2) base = 60;   // Kim Đan -> Nguyên Anh
        else return 0;

        double bonusFromQi = Math.min(20.0, bonusQi / 500.0);
        double chance = (base + bonusFromQi) * root.breakthroughBonus();
        if (realm < 2) chance = 100.0;
        return Math.max(10, Math.min(100, (int) Math.round(chance)));
    }

    /** Client/UI requests breakthrough confirmation or execution. */
    public static void requestBreakthrough(ServerPlayer player) {
        if (exempt(player)) return;
        CompoundTag d = data(player);
        int realm = realm(d);
        int tier = tier(d);
        if (realm >= MAX_REALM || tier < 9) {
            player.displayClientMessage(Component.literal("§7Chưa đủ tầng để đột phá đại cảnh giới."), true);
            return;
        }
        int need = COSTS[realm][8];
        int qi = d.getIntOr(QI, 0);
        if (qi < need) {
            player.displayClientMessage(Component.literal("§cTu vi chưa đủ (" + qi + "/" + need + ")."), true);
            return;
        }
        if (d.getIntOr(BREAKTHROUGH_CD, 0) > 0) {
            int sec = d.getIntOr(BREAKTHROUGH_CD, 0) / 20;
            player.displayClientMessage(Component.literal("§cĐang hồi phục sau đột phá, còn " + sec + "s."), true);
            return;
        }
        if (d.getBooleanOr(TRIB_ACTIVE, false)) {
            player.displayClientMessage(Component.literal("§eThiên kiếp đang diễn ra, hãy sinh tồn!"), true);
            return;
        }

        int chance = computeBreakthroughChance(d);
        if (!d.getBooleanOr(BREAKTHROUGH_PENDING, false)) {
            d.putBoolean(BREAKTHROUGH_PENDING, true);
            String extra = realm == 2 ? " §c(Sẽ kích hoạt Thiên Kiếp 3 đợt!)" : "";
            player.displayClientMessage(Component.literal(
                    "§6[Đột Phá] §fTỷ lệ thành công: §e" + chance + "%§f." + extra
                            + " Nhấn Đột Phá lần nữa để xác nhận (thất bại không rớt cảnh giới, chỉ phản phệ)."), false);
            sync(player);
            return;
        }

        d.putBoolean(BREAKTHROUGH_PENDING, false);
        if (realm == 2) {
            // Start Heavenly Tribulation for Kim Đan -> Nguyên Anh
            d.putBoolean(TRIB_ACTIVE, true);
            d.putInt(TRIB_TIMER, 100); // 5s warning
            d.putInt(TRIB_WAVE, 0);
            player.displayClientMessage(Component.literal(
                    "§4[Thiên Kiếp] §cMây đen hội tụ! 5 giây chuẩn bị trước khi Lôi Kiếp giáng xuống."), false);
            playGlobalSound(player, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.5F, 0.7F);
            sync(player);
            return;
        }

        attemptBreakthroughRoll(player, d, chance);
    }

    private static void attemptBreakthroughRoll(ServerPlayer player, CompoundTag d, int chance) {
        int realm = realm(d);
        int need = COSTS[realm][8];
        int roll = player.getRandom().nextInt(100) + 1;

        if (roll <= chance) {
            int overflow = Math.max(0, d.getIntOr(QI, 0) - need);
            int nextRealm = realm + 1;
            d.putInt(REALM, nextRealm);
            d.putInt(TIER, 1);
            d.putInt(QI, overflow / 2);
            d.putInt(BREAKTHROUGH_BONUS_QI, 0);
            d.putInt(ENERGY, MAX_ENERGY[nextRealm]);
            d.putBoolean(WEAK, false);
            d.putInt(BACKLASH_TICKS, 0);
            d.putInt(BREAKTHROUGH_CD, 200);
            player.displayClientMessage(Component.literal(
                    "§6§l[ĐỘT PHÁ THÀNH CÔNG] §eNgươi đã bước vào " + realmName(nextRealm, 1) + "!"), false);
            spawnBreakthroughEffects(player, nextRealm, true);
        } else {
            int lost = Math.max(100, (int) (need * 0.20));
            d.putInt(QI, Math.max(0, d.getIntOr(QI, 0) - lost));
            d.putInt(BREAKTHROUGH_BONUS_QI, 0);
            int backlashTicks = 20 * (25 + realm * 15);
            d.putInt(BACKLASH_TICKS, backlashTicks);
            d.putInt(BREAKTHROUGH_CD, 20 * 20);
            d.putInt(ENERGY, Math.max(0, energy(d) / 3));
            player.displayClientMessage(Component.literal(
                    "§c[Đột Phá Thất Bại] §7Tổn thất " + lost + " tu vi, chịu phản phệ " + (backlashTicks / 20) + "s!"), false);
            player.hurt(player.damageSources().magic(), 4.0F + realm * 2.0F);
            playGlobalSound(player, SoundEvents.GENERIC_EXPLODE.value(), 1.0F, 0.8F);
        }
        sync(player);
    }

    private static void tickTribulation(ServerPlayer player, CompoundTag d) {
        int timer = d.getIntOr(TRIB_TIMER, 0) - 1;
        int wave = d.getIntOr(TRIB_WAVE, 0);

        if (timer > 0 && player.level() instanceof ServerLevel level && timer % 10 == 0) {
            level.sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 6.0, player.getZ(),
                    18, 3.0, 0.5, 3.0, 0.02);
            if (timer == 60) {
                player.displayClientMessage(Component.literal("§c[Thiên Kiếp] §eĐợt 1 sắp giáng xuống!"), true);
            } else if (timer == 40) {
                player.displayClientMessage(Component.literal("§c[Thiên Kiếp] §eĐợt 2 sắp giáng xuống!"), true);
            } else if (timer == 20) {
                player.displayClientMessage(Component.literal("§c[Thiên Kiếp] §eĐợt 3 (Cuối) sắp giáng xuống!"), true);
            }
        }

        if (timer <= 0) {
            wave++;
            if (player.level() instanceof ServerLevel level) {
                var bolt = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
                if (bolt != null) {
                    bolt.setPos(player.getX(), player.getY(), player.getZ());
                    bolt.setVisualOnly(true);
                    level.addFreshEntity(bolt);
                }
            }
            float dmg = 5.0F + wave * 2.5F;
            if ((d.getIntOr(ABILITIES, 0) & GUARD) != 0) dmg *= 0.65F;
            player.hurt(player.damageSources().lightningBolt(), dmg);
            player.displayClientMessage(Component.literal("§e[Thiên Kiếp] §fSấm sét đợt " + wave + "/3 giáng xuống!"), true);

            if (wave >= 3) {
                d.putBoolean(TRIB_ACTIVE, false);
                d.putInt(TRIB_TIMER, 0);
                d.putInt(TRIB_WAVE, 0);
                if (player.isAlive()) {
                    int chance = computeBreakthroughChance(d);
                    attemptBreakthroughRoll(player, d, Math.max(75, chance));
                }
                return;
            }
            d.putInt(TRIB_WAVE, wave);
            d.putInt(TRIB_TIMER, 80); // 4s between waves
            return;
        }
        d.putInt(TRIB_TIMER, timer);
    }

    /** Returns false when the player is already at the max cap, so the stone is not consumed. */
    static boolean absorb(ServerPlayer player, int value) {
        CompoundTag d = data(player);
        ensureInitialized(player);
        int realm = realm(d);
        int tier = tier(d);
        if (COSTS[realm][tier - 1] == 0) return false;

        SpiritRoot root = spiritRoot(d);
        int gained = Math.max(1, (int) Math.round(value * root.qiGainMult()));
        int curQi = d.getIntOr(QI, 0) + gained;

        if (tier == 9) {
            int need = COSTS[realm][8];
            if (curQi > need) {
                int extra = curQi - need;
                d.putInt(BREAKTHROUGH_BONUS_QI, d.getIntOr(BREAKTHROUGH_BONUS_QI, 0) + extra);
                curQi = need;
            }
        }
        d.putInt(QI, curQi);
        player.displayClientMessage(Component.literal("§bHấp thụ linh thạch: §f+" + gained + " tu vi"), true);
        advanceMinorTiers(player, d);
        sync(player);
        return true;
    }

    static void toggle(ServerPlayer player, int ability) {
        if (exempt(player)) return;
        CompoundTag d = data(player);
        ensureInitialized(player);
        int realm = realm(d);
        if (d.getBooleanOr(WEAK, false)) return;

        if (ability == FLY || ability == GUARD || ability == POWER || ability == DASH) {
            if (realm < 1) return;
        } else if (ability == PRESSURE || ability == BURST) {
            if (realm < 2) return;
            if (ability == BURST && (d.getIntOr(ABILITIES, 0) & BURST) == 0 && d.getIntOr(CD_BURST, 0) > 0) {
                player.displayClientMessage(Component.literal("§cKim Đan Bộc Phát đang hồi chiêu."), true);
                return;
            }
        } else if (ability == SENSE) {
            if (realm < 3) return;
        } else {
            return;
        }

        int next = d.getIntOr(ABILITIES, 0) ^ ability;
        if (ability == BURST && (next & BURST) != 0) {
            d.putInt(CD_BURST, 20 * 18);
            player.displayClientMessage(Component.literal("§6Kim Đan Bộc Phát! §eSát thương bùng nổ!"), true);
        }
        d.putInt(ABILITIES, next);
        sync(player);
    }

    /** Nguyên Anh: Thuấn di (short-range blink), with a server-side safe destination check. */
    public static void triggerBlink(ServerPlayer player) {
        if (exempt(player)) return;
        CompoundTag d = data(player);
        if (realm(d) < 3 || d.getBooleanOr(WEAK, false)) return;
        if (d.getIntOr(CD_BLINK, 0) > 0) {
            player.displayClientMessage(Component.literal("§7Thuấn di đang hồi chiêu (" + (d.getIntOr(CD_BLINK, 0) / 20) + "s)."), true);
            return;
        }

        int cost = 180;
        int currentEnergy = energy(d);
        if (currentEnergy < cost) {
            player.displayClientMessage(Component.literal("§cKhông đủ linh khí để Thuấn di."), true);
            return;
        }

        Vec3 look = player.getLookAngle().normalize();
        Vec3 desired = player.position().add(look.scale(10.0));
        java.util.Optional<Vec3> safeDestination = SafeBlinkService.findSafeDestination(player, desired);
        if (safeDestination.isEmpty()) {
            player.displayClientMessage(Component.literal("§cKhông tìm thấy vị trí an toàn để Thuấn di."), true);
            return;
        }

        Vec3 target = safeDestination.get();
        d.putInt(ENERGY, currentEnergy - cost);
        d.putInt(PAUSE, 40);
        d.putInt(CD_BLINK, 20 * 6);
        d.putBoolean(SOFT_FALL, true);
        player.teleportTo(target.x, target.y, target.z);
        playGlobalSound(player, SoundEvents.ENDERMAN_TELEPORT, 1.0F, 1.1F);
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1.0, player.getZ(), 24, 0.5, 0.8, 0.5, 0.05);
        }
        sync(player);
    }

    private static void applyAuraPressure(ServerPlayer player, double radius) {
        AABB box = player.getBoundingBox().inflate(radius);
        List<LivingEntity> entities = player.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive());
        for (LivingEntity target : entities) {
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 1, true, false));
            target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 50, 0, true, false));
        }
    }

    private static void applyDivineSense(ServerPlayer player, double radius) {
        AABB box = player.getBoundingBox().inflate(radius);
        List<LivingEntity> entities = player.level().getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive());
        for (LivingEntity target : entities) {
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, true, false));
        }
    }

    private static void updateFlight(ServerPlayer player, CompoundTag d, boolean on) {
        var abilities = player.getAbilities();
        if (on) {
            if (!abilities.mayfly) {
                abilities.mayfly = true;
                d.putBoolean(FLIGHT, true);
                player.onUpdateAbilities();
            }
        } else if (d.getBooleanOr(FLIGHT, false)) {
            if (!player.onGround()) d.putBoolean(SOFT_FALL, true);
            abilities.mayfly = false;
            abilities.flying = false;
            d.putBoolean(FLIGHT, false);
            player.onUpdateAbilities();
        }
    }

    static float outgoingDamage(ServerPlayer player, DamageSource source, float amount) {
        if (exempt(player)) return amount;
        CompoundTag d = data(player);
        SpiritRoot root = spiritRoot(d);
        int realm = realm(d);
        int backlash = d.getIntOr(BACKLASH_TICKS, 0);

        float result = amount * (float) root.damageMult();
        if (backlash > 0) result *= 0.70F;
        if (d.getBooleanOr(WEAK, false)) return result * 0.5F;

        int flags = d.getIntOr(ABILITIES, 0);
        int energy = energy(d);
        if (source.getDirectEntity() == player && energy > 0) {
            if ((flags & BURST) != 0) {
                d.putInt(ENERGY, Math.max(0, energy - 45));
                d.putInt(PAUSE, 60);
                result *= 1.85F;
            } else if ((flags & POWER) != 0) {
                d.putInt(ENERGY, Math.max(0, energy - 10));
                d.putInt(PAUSE, 60);
                result *= (realm >= 2 ? 1.55F : 1.35F);
            }
        }
        return result;
    }

    static float incomingDamage(ServerPlayer player, DamageSource source, float amount) {
        if (exempt(player) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return amount;
        CompoundTag d = data(player);
        int realm = realm(d);
        SpiritRoot root = spiritRoot(d);

        if (source.is(DamageTypeTags.IS_FALL) && d.getBooleanOr(SOFT_FALL, false)) {
            d.putBoolean(SOFT_FALL, false);
            return 0;
        }

        float result = amount / (float) root.defenseMult();
        if (d.getIntOr(BACKLASH_TICKS, 0) > 0) result *= 1.25F;
        if (d.getBooleanOr(WEAK, false)) result *= 1.5F;

        int flags = d.getIntOr(ABILITIES, 0);
        int energy = energy(d);
        if ((flags & GUARD) != 0 && energy > 0) {
            float guardRatio = realm >= 3 ? 0.68F : realm == 2 ? 0.58F : 0.42F;
            float blocked = result * guardRatio;
            int cost = (int) Math.ceil(blocked * 3.5);
            if (cost > energy) {
                cost = energy;
                blocked = energy / 3.5F;
            }
            d.putInt(ENERGY, energy - cost);
            d.putInt(PAUSE, 60);
            result -= blocked;
        }

        // Nguyên Anh tái sinh: cheat lethal damage once every 180s
        if (result >= player.getHealth() && realm >= 3 && d.getIntOr(CD_REBIRTH, 0) == 0) {
            d.putInt(CD_REBIRTH, 20 * 180);
            d.putInt(ENERGY, Math.max(energy(d), MAX_ENERGY[3] / 2));
            player.setHealth(Math.max(6.0F, player.getMaxHealth() * 0.45F));
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 80, 2, false, true));
            player.displayClientMessage(Component.literal("§6§l[Nguyên Anh Tái Sinh] §eNguyên thần hộ thể, thoát khỏi tử kiếp!"), false);
            spawnBreakthroughEffects(player, 3, true);
            sync(player);
            return 0;
        }
        return Math.max(0, result);
    }

    private static void spawnBreakthroughEffects(ServerPlayer player, int realm, boolean major) {
        if (!(player.level() instanceof ServerLevel level)) return;
        int count = major ? 65 + realm * 25 : 22;
        var particle = realm >= 3 ? ParticleTypes.SOUL_FIRE_FLAME : realm == 2 ? ParticleTypes.FLAME : ParticleTypes.END_ROD;
        level.sendParticles(particle, player.getX(), player.getY() + 1.0, player.getZ(), count, 1.8, 1.2, 1.8, 0.06);
        if (major) {
            playGlobalSound(player, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.2F, 0.9F);
        }
    }

    private static void playGlobalSound(ServerPlayer player, net.minecraft.sounds.SoundEvent sound, float vol, float pitch) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, vol, pitch);
    }

    private static void sync(ServerPlayer player) {
        CompoundTag d = data(player);
        int realm = realm(d);
        int tier = tier(d);
        int flags = d.getIntOr(ABILITIES, 0)
                | (d.getBooleanOr(WEAK, false) ? WEAK_FLAG : 0)
                | (d.getBooleanOr(TRIB_ACTIVE, false) ? TRIB_FLAG : 0);
        int chance = tier == 9 && realm < MAX_REALM ? computeBreakthroughChance(d) : 0;
        int backlashSec = d.getIntOr(BACKLASH_TICKS, 0) / 20;
        CultivationNetwork.send(
                player,
                d.getIntOr(QI, 0),
                COSTS[realm][tier - 1],
                realm,
                tier,
                energy(d),
                MAX_ENERGY[realm],
                flags,
                spiritRoot(d).name(),
                chance,
                backlashSec
        );
    }

    private static String realmName(int realm, int tier) {
        String stage = tier <= 3 ? "sơ kỳ" : tier <= 6 ? "trung kỳ" : "hậu kỳ";
        return REALM_NAMES[realm] + " " + stage + " tầng " + tier;
    }

    private static void applyStats(ServerPlayer player, int realm, int tier, SpiritRoot root,
                                   boolean dash, boolean burst, boolean weak, boolean backlash) {
        var add = AttributeModifier.Operation.ADD_VALUE;
        var multiply = AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        setModifier(player.getAttribute(Attributes.MAX_HEALTH), "cultivation_health", HEALTH[realm][tier - 1], add);
        setModifier(speed, "cultivation_speed", SPEED[realm][tier - 1], add);
        setModifier(player.getAttribute(Attributes.ATTACK_DAMAGE), "cultivation_damage", DAMAGE[realm][tier - 1], add);

        double speedMult = 0.0;
        if (dash) speedMult += (realm >= 2 ? 0.55 : 0.35);
        if (burst) speedMult += 0.20;
        if (backlash) speedMult -= 0.25;
        if (weak) speedMult -= 0.50;
        setModifier(speed, "cultivation_dynamic_speed", speedMult, multiply);
    }

    private static void setModifier(AttributeInstance attribute, String name, double amount,
                                    AttributeModifier.Operation operation) {
        if (attribute == null) return;
        Identifier id = Identifier.fromNamespaceAndPath(TienDaoMod.MOD_ID, name);
        AttributeModifier current = attribute.getModifier(id);
        if (current != null && current.amount() == amount) return;
        attribute.removeModifier(id);
        if (amount != 0) attribute.addPermanentModifier(new AttributeModifier(id, amount, operation));
    }
}
