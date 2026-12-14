package net.minecraft.spearcore.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.spearcore.event.SpearChargePhaseEvent;
import net.minecraft.spearcore.event.SpearDamageEvent;
import net.minecraft.spearcore.event.SpearHitEvent;
import net.minecraft.spearcore.init.SpearAttributes;
import net.minecraft.spearcore.init.SpearSounds;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.spearcore.init.SpearDamageTypes;
import net.minecraft.spearcore.util.KnownMovementAccessor;
import net.minecraft.spearcore.util.SpearCollision;
import net.minecraft.spearcore.util.SpearCondition;
import net.minecraft.spearcore.util.SpearCooldownAccessor;
import net.minecraft.spearcore.util.UseSpearSpecialEntity;
import net.minecraftforge.common.MinecraftForge;

import java.util.*;
import java.util.function.Predicate;
import net.minecraftforge.common.ForgeMod;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.spearcore.init.SpearEnchantments;
import net.minecraft.spearcore.util.SpearRules;

/**
 * SpearItem — 矛的核心类，严格基于 J库 ItemToolBaseSpearBase 移植。
 */
public abstract class SpearItem extends Item {

    public SpearItem(Properties properties) {
        super(properties);
    }

    // ========== 基础属性 ==========
    public abstract float getAttackDuration();
    public abstract float getDamageMultiplier();
    public abstract SoundEvent getUseSound();
    public abstract SoundEvent getHitSound();
    public abstract SoundEvent getAttackSound();

    // ========== 蓄力阶段相关 ==========
    public abstract int getDelayTicks();
    public abstract int getDismountEndTick();
    public abstract int getKnockbackEndTick();
    public abstract int getDamageEndTick();
    public abstract Optional<SpearCondition> getDismountConditions();
    public abstract Optional<SpearCondition> getKnockbackConditions();
    public abstract Optional<SpearCondition> getDamageConditions();
    public abstract float getForwardMovement();
    public abstract float getMinRange();
    public abstract float getMaxRange();
    public abstract float getHitboxMargin();
    public abstract float getHitboxMargin2();
    public abstract int getContactCooldownTicks();
    public abstract float getSwingTimes();
    public abstract float getMinCreativeRange();
    public abstract float getMaxCreativeRange();
    public abstract float getMobFactor();
    public abstract boolean dealsKnockback();
    public abstract boolean dismounts();

    protected int getSpearEnchantmentValue() { return 0; }
    protected boolean canRepair(ItemStack stack, ItemStack repairCandidate) { return false; }
    /** 蓄力阶段缓存，用于阶段变更检测 */
    private final WeakHashMap<LivingEntity, SpearChargePhaseEvent.Phase> spearPhaseCache =
            new WeakHashMap<>();
    /** 该实体是否正在蓄力持矛 */
    public static boolean isChargingSpear(LivingEntity entity) {
        return entity.isUsingItem()
                && !entity.getUseItem().isEmpty()
                && entity.getUseItem().getItem() instanceof SpearItem;
    }

    /** 蓄力进度 0~1 */
    public static float getSpearChargeProgress(LivingEntity entity) {
        if (!isChargingSpear(entity)
                || !(entity.getUseItem().getItem() instanceof SpearItem spear)) return 0.0F;
        ItemStack stack = entity.getUseItem();
        int usedTicks = stack.getUseDuration() - entity.getUseItemRemainingTicks();
        return Mth.clamp(usedTicks / (float) spear.getDamageEndTick(), 0.0F, 1.0F);
    }
    protected static double getSpearMultiplier(LivingEntity entity,
                                               net.minecraft.world.entity.ai.attributes.Attribute attribute) {
        var instance = entity.getAttribute(attribute);
        return instance != null ? instance.getValue() : 1.0;
    }
    // ========== getKnownMovement / getMotion（J库 static） ==========

    private static Vec3 getKnownMovement(Entity entity) {
        if (entity instanceof KnownMovementAccessor accessor && entity instanceof ServerPlayer && entity.isAlive()) {
            return accessor.GetKnownMovement();
        }
        LivingEntity rider = entity.getControllingPassenger();
        if (rider instanceof Player && entity.isAlive()) {
            return getKnownMovement(rider);
        }
        return entity.getDeltaMovement();
    }

    public static Vec3 getMotion(Entity entity) {
        if (!(entity instanceof Player)
                && !(entity instanceof UseSpearSpecialEntity u && u.isJerotesSpearGetMotionLikePlayer())
                && entity.isPassenger()) {
            entity = entity.getRootVehicle();
        }
        Vec3 vec3 = getKnownMovement(entity).scale(20.0);
        if (entity.onGround()) {
            return vec3.with(Direction.Axis.Y, 0.0);
        }
        return vec3;
    }

    // ========== effectiveMinRange / effectiveMaxRange（J库） ==========

    public float effectiveMinRange(Entity entity) {
        // MODDED：最小距离归零，贴脸也能戳刺/蓄力。
        if (SpearRules.ignoresMinRange()) return 0.0f;
        if (entity instanceof Player player) {
            if (player.isSpectator()) return 0.0f;
            return player.isCreative() ? getMinCreativeRange() : getMinRange();
        }
        return getMinRange() * getMobFactor();
    }

    public float effectiveMaxRange(Entity entity) {
        if (entity instanceof Player player) {
            return (player.isCreative() ? getMaxCreativeRange() : getMaxRange())
                    + (player.getAttribute(ForgeMod.ENTITY_REACH.get()) != null
                    ? (float) Math.max(0, player.getAttributeValue(ForgeMod.ENTITY_REACH.get()) - 3) : 0);
        }
        return getMaxRange() * getMobFactor()
                + (entity instanceof LivingEntity le && le.getAttribute(ForgeMod.ENTITY_REACH.get()) != null
                ? (float) Math.max(0, le.getAttributeValue(ForgeMod.ENTITY_REACH.get()) - 3) : 0);
    }

    // ========== use（J库） ==========

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return 72000;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // 冷却期间不能起手蓄力（基岩版戳刺后的后摇，以及基岩版的使用冷却本身）。
        if (player.getCooldowns().isOnCooldown(this)) {
            return InteractionResultHolder.pass(stack);
        }
        // 基岩版不能用副手举矛蓄力。
        if (hand == InteractionHand.OFF_HAND && SpearRules.blocksOffhandCharging()) {
            return InteractionResultHolder.pass(stack);
        }
        player.startUsingItem(hand);
        makeSound(player);
        return InteractionResultHolder.consume(stack);
    }

    private void makeSound(Entity entity) {
        if (entity instanceof Player player) {
            entity.level().playSound(player, entity.getX(), entity.getY(), entity.getZ(),
                    getUseSound(), entity.getSoundSource(), 1.0f, 1.0f);
        } else {
            entity.level().playSound(null, entity.getX(), entity.getY(), entity.getZ(),
                    getUseSound(), entity.getSoundSource(), 1.0f, 1.0f);
        }
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return false;
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return !player.isCreative();
    }

    public int computeDamageUseDuration() {
        return getDelayTicks() + getDamageConditions().map(SpearCondition::maxDurationTicks).orElse(0);
    }

    /** 按这个长矛的攻击速度折算出来的使用冷却 tick 数（基岩版戳刺冷却 / 戳刺后摇都用它）。 */
    public int getUseCooldownTicks() {
        return Math.round(getAttackDuration() * 20.0F);
    }

    /**
     * 蓄力伤害的基线。
     *
     * <p>JAVA：取裸武器攻击力，力量/虚弱等修饰符不算（原版 MC-302778）。</p>
     * <p>BEDROCK：取包含修饰符的攻击力，力量药水会加进蓄力伤害。</p>
     */
    public float chargeBaseDamage(LivingEntity user) {
        if (user.getAttribute(Attributes.ATTACK_DAMAGE) == null) return 0.0F;
        double value = SpearRules.chargeGainsAttributeModifiers()
                ? user.getAttributeValue(Attributes.ATTACK_DAMAGE)
                : user.getAttributeBaseValue(Attributes.ATTACK_DAMAGE);
        return (float) value;
    }
    private SpearChargePhaseEvent.Phase getCurrentPhase(int usedTicks) {
        if (usedTicks < getDelayTicks()) return SpearChargePhaseEvent.Phase.DELAY;
        if (usedTicks < getDismountEndTick()) return SpearChargePhaseEvent.Phase.DISMOUNT;
        if (usedTicks < getKnockbackEndTick()) return SpearChargePhaseEvent.Phase.KNOCKBACK;
        return SpearChargePhaseEvent.Phase.DAMAGE;
    }
    // ========== onUseTick — 等价于 J库 damageEntities ==========

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remainingTicks) {
        if (level.isClientSide) return;

        if (user instanceof Player player && player.getCooldowns().isOnCooldown(this)) {
            player.stopUsingItem();
            return;
        }

        int usedTicks = stack.getUseDuration() - remainingTicks;
        //阶段变更检测
        SpearChargePhaseEvent.Phase phase = getCurrentPhase(usedTicks);
        if (spearPhaseCache.get(user) != phase) {
            spearPhaseCache.put(user, phase);
            MinecraftForge.EVENT_BUS.post(new SpearChargePhaseEvent(user, phase));
        }
        if (usedTicks < getDelayTicks()) return;
        int effectiveTicks = usedTicks - getDelayTicks();

        if (usedTicks >= getDamageEndTick()) {
            user.stopUsingItem();
            return;
        }

        Vec3 look = user.getLookAngle();
        double attackerSpeed = look.dot(getMotion(user));

        // J库 needSpeed 逻辑
        float needSpeed = user instanceof Player ? 1.0f : 0.2f;
        if (user instanceof UseSpearSpecialEntity u) {
            needSpeed = u.getJerotesSpearNeedSpeed();
        }

        double baseDamage = chargeBaseDamage(user);

        boolean hitSomething = false;

        for (EntityHitResult hit : getHitEntitiesAlong(user, this, getHitboxMargin(),
                entity -> canHitEntity(user, entity))) {
            Entity target = hit.getEntity();
            if (!(target instanceof LivingEntity)) continue;

            // 蓄力重复命中：JAVA 每个目标每次蓄力只结算一次；BEDROCK 用 10 tick 接触冷却。
            if (user instanceof SpearCooldownAccessor accessor
                    && accessor.WasRecentlyStabbed(target,
                            SpearRules.chargeRepeatCooldownTicks(getContactCooldownTicks()))) {
                continue;
            }

            double targetSpeed = look.dot(getMotion(target));
            double relSpeed = Math.max(0.0, attackerSpeed - targetSpeed);
            if (user instanceof UseSpearSpecialEntity u) {
                relSpeed *= u.getJerotesSpearDamageMultiple();
            }

            boolean canDismount = dismounts() && getDismountConditions().isPresent()
                    && getDismountConditions().get().test(effectiveTicks, attackerSpeed, relSpeed, needSpeed);
            boolean canKnockback = dealsKnockback() && getKnockbackConditions().isPresent()
                    && getKnockbackConditions().get().test(effectiveTicks, attackerSpeed, relSpeed, needSpeed);
            boolean canDamage = getDamageConditions().isPresent()
                    && getDamageConditions().get().test(effectiveTicks, attackerSpeed, relSpeed, needSpeed);

            if (!canDismount && !canKnockback && !canDamage) continue;

            float damage = (float) baseDamage + (float) Mth.floor(relSpeed * (double) getDamageMultiplier());
            double attrMult = getSpearMultiplier(user, SpearAttributes.SPEAR_CHARGE_MULTIPLIER.get());
            SpearDamageEvent event = new SpearDamageEvent(user, target,
                    damage, SpearDamageEvent.AttackType.CHARGE);
            MinecraftForge.EVENT_BUS.post(event);
            damage *= (float) (attrMult * event.getMultiplier());
            boolean applied = stabAttack(
                    SlotUtil.slotForHand(user, user.getUsedItemHand()),
                    target, damage, canDamage, canKnockback, canDismount, user,
                    SpearDamageEvent.AttackType.CHARGE);
            if (applied && user instanceof SpearCooldownAccessor accessor) {
                accessor.RememberStabbedEntity(target);
            }
            hitSomething |= applied;
        }

        if (hitSomething) {
            user.level().broadcastEntityEvent(user, (byte) 2);
        }
    }

    // ========== attack（J库） ==========

    public void attack(LivingEntity attacker, EquipmentSlot slot) {
        float baseDamage = attacker.getAttribute(Attributes.ATTACK_DAMAGE) != null
                ? (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0f;
        boolean hitSomething = false;

        for (EntityHitResult hit : getHitEntitiesAlong(attacker, this, getHitboxMargin2(),
                entity -> canHitEntity(attacker, entity))) {
            hitSomething |= stabAttack(slot, hit.getEntity(), baseDamage, true,
                    dealsKnockback(), dismounts(), attacker,
                    SpearDamageEvent.AttackType.STAB);
        }

        if (attacker instanceof ServerPlayer serverPlayer) {
            serverPlayer.resetAttackStrengthTicker();
        }
        jerotesLungeForwardMaybe(attacker);

        if (hitSomething) {
            attacker.level().playSound(null, attacker.getX(), attacker.getY(), attacker.getZ(),
                    getHitSound(), SoundSource.PLAYERS, 1.0f, 1.0f);
        }
        attacker.level().playSound(null, attacker.getX(), attacker.getY(), attacker.getZ(),
                getAttackSound(), SoundSource.PLAYERS, 1.0f, 1.0f);
        attacker.swing(InteractionHand.MAIN_HAND, false);
    }

    // ========== performStabAttack（兼容 SpearStabAttackPacket） ==========

    public boolean performStabAttack(LivingEntity attacker, ItemStack stack, EquipmentSlot slot, boolean playSound) {
        if (attacker.level().isClientSide || stack.isEmpty() || stack.getItem() != this) return false;
        if (attacker instanceof Player player && !canPlayerPerformStab(player, this)) return false;

        Vec3 look = attacker.getLookAngle();
        double attackerSpeed = Math.max(0.0, look.dot(getMotion(attacker)));

        float baseDamage = (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float damage = baseDamage;
        // 速度加成是 MODDED 专有行为；Java / 基岩版戳刺只看武器攻击力。
        if (SpearRules.hasJabSpeedBonus()) {
            damage += (float) Mth.floor(attackerSpeed * getDamageMultiplier());
        }

        double attrMult = getSpearMultiplier(attacker, SpearAttributes.SPEAR_STAB_MULTIPLIER.get());
        SpearDamageEvent event = new SpearDamageEvent(attacker, /* 首个目标暂填 null */ null,
                damage, SpearDamageEvent.AttackType.STAB);
        MinecraftForge.EVENT_BUS.post(event);
        damage *= (float) (attrMult * event.getMultiplier());

        boolean hitSomething = false;
        if (playSound) {
            attacker.level().playSound(null, attacker.getX(), attacker.getY(), attacker.getZ(),
                    getAttackSound(), SoundSource.PLAYERS, 1.0F, 1.0F);
        }

        for (EntityHitResult hit : getHitEntitiesAlong(attacker, this, getHitboxMargin2(),
                entity -> canHitEntity(attacker, entity))) {
            Entity target = hit.getEntity();
            if (SpearRules.hasJabRepeatCooldown()
                    && attacker instanceof SpearCooldownAccessor accessor
                    && accessor.WasRecentlyStabbed(target, getContactCooldownTicks())) {
                continue;
            }
            // 与 26.1.2 原版一致：左键穿刺也要过原版附魔伤害修正。
            // 1.20.1 的 API 是 getDamageBonus(ItemStack, MobType)。
            DamageSource spearSource = SpearDamageTypes.spear(attacker.level(), attacker);
            float finalDamage = damage;
            if (target instanceof LivingEntity livingTarget) {
                finalDamage += EnchantmentHelper.getDamageBonus(stack, livingTarget.getMobType());
            }
            if (target.hurt(spearSource, finalDamage)) {
                // 与蓄力路径一致，命中后把效果转发给 hurtEnemy 钩子
                if (target instanceof LivingEntity livingTarget && attacker instanceof Player player) {
                    stack.hurtEnemy(livingTarget, player);
                }
                hitSomething = true;
                stack.hurtAndBreak(1, attacker, e -> e.broadcastBreakEvent(slot));
                if (dealsKnockback()) {
                    // 与原版一致：0.4 基础击退 + 附魔击退加成
                    causeExtraKnockback(attacker, target,
                            0.4F + EnchantmentHelper.getKnockbackBonus(attacker), target.getDeltaMovement());
                }
                if (attacker instanceof Player player) {
                    player.setLastHurtMob(target);
                }
                MinecraftForge.EVENT_BUS.post(new SpearHitEvent(attacker, target, damage,
                        SpearDamageEvent.AttackType.STAB));
                if (attacker instanceof SpearCooldownAccessor accessor) {
                    accessor.RememberStabbedEntity(target);
                }
            }
        }

        // 基岩版：戳中之后进入使用冷却，且背包里所有长矛共用同一个冷却。
        if (hitSomething && attacker instanceof Player player) {
            applyUseCooldown(player, this);
            // 基岩版还有一个"戳完不能马上蓄力"的后摇；JAVA 冷却模型下用物品冷却单独挂上。
            int delay = SpearRules.jabToChargeDelayTicks(getUseCooldownTicks());
            if (delay > 0 && !SpearRules.usesUseCooldown()) {
                player.getCooldowns().addCooldown(this, delay);
            }
        }

        if (hitSomething) {
            attacker.level().broadcastEntityEvent(attacker, (byte) 2);
            attacker.level().playSound(null, attacker.getX(), attacker.getY(), attacker.getZ(),
                    getHitSound(), SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        jerotesLungeForwardMaybe(attacker);
        return hitSomething;
    }

    public static boolean canPlayerPerformStab(Player player, SpearItem spear) {
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }
        // 只有基岩版的使用冷却会挡住下一次戳刺；JAVA 冷却模型下物品冷却只用来挡蓄力（戳刺后摇）。
        if (SpearRules.usesUseCooldown() && player.getCooldowns().isOnCooldown(spear)) {
            return false;
        }
        // 基岩版用使用冷却；Java 版必须等原版攻击蓄力条回满。
        return SpearRules.usesUseCooldown() || player.getAttackStrengthScale(0.0F) >= 0.95F;
    }

    /** 把一个时长按这个长矛的攻击速度折算成使用冷却，并给背包里所有长矛都挂上。 */
    private static void applyUseCooldown(Player player, SpearItem spear) {
        if (!SpearRules.usesUseCooldown()) {
            return;
        }
        int ticks = Math.round(spear.getAttackDuration() * 20.0F);
        for (ItemStack stack : player.getInventory().items) {
            if (stack.getItem() instanceof SpearItem other) {
                player.getCooldowns().addCooldown(other, ticks);
            }
        }
        if (player.getOffhandItem().getItem() instanceof SpearItem other) {
            player.getCooldowns().addCooldown(other, ticks);
        }
    }

    // ========== stabAttack（J库核心） ==========

    private boolean stabAttack(EquipmentSlot slot, Entity target, float damage, boolean canDamage,
                               boolean canKnockback, boolean canDismount, LivingEntity attacker,
                               SpearDamageEvent.AttackType attackType) {
        Level level = attacker.level();
        if (!(level instanceof ServerLevel serverLevel)) return false;

        ItemStack stack = attacker.getItemBySlot(slot);
        DamageSource damageSource = SpearDamageTypes.spear(level, attacker);

        float finalDamage = damage;
        Vec3 preMotion = target.getDeltaMovement();
        boolean hitSomething = canKnockback;

        boolean damaged = false;
        if (canDamage) {
            // 与 26.1.2 原版矛一致：伤害要过原版附魔修正（锋利/亡灵杀手/节肢杀手等）。
            // 1.20.1 的 API 是 getDamageBonus(ItemStack, MobType)。
            if (target instanceof LivingEntity livingTarget) {
                finalDamage += EnchantmentHelper.getDamageBonus(stack, livingTarget.getMobType());
            }
            damaged = target.hurt(damageSource, finalDamage);
            hitSomething |= damaged;
        }

        if (canKnockback) {
            // 与原版一致：0.4 基础击退 + 附魔击退加成（1.20.1 用 getKnockbackBonus）
            causeExtraKnockback(attacker, target,
                    0.4f + EnchantmentHelper.getKnockbackBonus(attacker), preMotion);
        }

        if (canDismount && target.isPassenger()) {
            hitSomething = true;
            target.stopRiding();
        }

        if (target instanceof LivingEntity livingTarget && attacker instanceof Player player) {
            stack.hurtEnemy(livingTarget, player);
        }

        if (!hitSomething) return false;
        MinecraftForge.EVENT_BUS.post(new SpearHitEvent(attacker, target, damage, attackType));
        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                getHitSound(), SoundSource.PLAYERS, 1.0F, 1.0F);
        attacker.setLastHurtMob(target);
        stack.hurtAndBreak(1, attacker, e -> e.broadcastBreakEvent(slot));
        return true;
    }

    // ========== causeExtraKnockback（J库） ==========

    private static void causeExtraKnockback(LivingEntity attacker, Entity target, float strength, Vec3 preMotion) {
        boolean asPlayer = attacker instanceof Player
                || (attacker instanceof UseSpearSpecialEntity u && u.isJerotesSpearCauseExtraKnockbackPlayer());

        // 命中后是否把攻击者自己也减速（水平速度 ×0.6）并取消奔跑。
        // JAVA（默认）保留原版这股"撞完得重新起跑"的手感；MODDED 则保持速度与奔跑状态。
        boolean slowDownAttacker = SpearRules.slowsDownAttackerOnHit();

        if (asPlayer) {
            if (strength > 0.0f) {
                if (target instanceof LivingEntity living) {
                    living.knockback(strength, Mth.sin(attacker.getYRot() * ((float) Math.PI / 180)),
                            -Mth.cos(attacker.getYRot() * ((float) Math.PI / 180)));
                } else {
                    target.push(-Mth.sin(attacker.getYRot() * ((float) Math.PI / 180)) * strength, 0.1,
                            Mth.cos(attacker.getYRot() * ((float) Math.PI / 180)) * strength);
                }
                if (slowDownAttacker) {
                    attacker.setDeltaMovement(attacker.getDeltaMovement().multiply(0.6, 1.0, 0.6));
                    attacker.setSprinting(false);
                }
            }
            if (target instanceof ServerPlayer serverPlayer && target.hurtMarked) {
                serverPlayer.connection.send(
                        new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(target));
                target.hurtMarked = false;
                target.setDeltaMovement(preMotion);
            }
        } else {
            if (strength > 0.0f && target instanceof LivingEntity living) {
                living.knockback(strength, Mth.sin(attacker.getYRot() * ((float) Math.PI / 180)),
                        -Mth.cos(attacker.getYRot() * ((float) Math.PI / 180)));
                if (slowDownAttacker) {
                    attacker.setDeltaMovement(attacker.getDeltaMovement().multiply(0.6, 1.0, 0.6));
                }
            }
        }
    }

    // ========== canHitEntity（J库 static） ==========

    public static boolean canHitEntity(Entity attacker, Entity target) {
        if (!target.canBeHitByProjectile()) return false;
        if (!target.isAlive() || target == attacker) return false;
        if (target == attacker.getVehicle()) return false;
        if (attacker.isPassengerOfSameVehicle(target)) return false;
        if (attacker instanceof Player p1 && target instanceof Player p2 && !p1.canHarmPlayer(p2)) return false;
        return hasLineOfSight(attacker, target);
    }

    public static boolean hasLineOfSight(Entity from, Entity to) {
        if (to.level() != from.level()) return false;
        Vec3 fromEye = from.getEyePosition();
        Vec3 toCenter = to.position().add(0, to.getBbHeight() / 2, 0);
        BlockHitResult hit = from.level().clip(
                new ClipContext(fromEye, toCenter, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, from));
        return hit.getType() == HitResult.Type.MISS;
    }

    // ========== getHitEntitiesAlong（J库） ==========

    /** 客户端渲染实体比服务器晚约 3 tick；移动靶补偿按这个 tick 数回退。 */
    private static final double MOVING_TARGET_COMPENSATION_TICKS = 3.0;

    public static List<EntityHitResult> getHitEntitiesAlong(LivingEntity user, SpearItem spear,
                                                             float hitboxMargin, Predicate<Entity> predicate) {
        Vec3 look = getHeadLookAngle(user);
        Vec3 eyePos = user.getEyePosition();
        Vec3 start = eyePos.add(look.scale(spear.effectiveMinRange(user)));
        double speedBonus = getKnownMovement(user).dot(look);
        Vec3 end = eyePos.add(look.scale((double) spear.effectiveMaxRange(user) + Math.max(0.0, speedBonus)));

        Level level = user.level();
        BlockHitResult blockHit = clipIncludingBorder(
                new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, user), level);
        if (blockHit.getType() != HitResult.Type.MISS) {
            end = blockHit.getLocation();
        }

        AABB searchBox = AABB.ofSize(start, hitboxMargin, hitboxMargin, hitboxMargin)
                .expandTowards(end.subtract(start)).inflate(1.0 + movingTargetCompensation(user));

        List<EntityHitResult> results = new ArrayList<>();
        for (Entity target : level.getEntities(user, searchBox, predicate)) {
            AABB targetBox = compensatedTargetBox(user, target, hitboxMargin);
            if (targetBox.contains(start)) {
                results.add(new EntityHitResult(target, start));
                continue;
            }
            Optional<Vec3> hit = targetBox.clip(start, end);
            hit.ifPresent(vec3 -> results.add(new EntityHitResult(target, vec3)));
        }

        results.sort((a, b) -> Double.compare(
                a.getLocation().distanceToSqr(start),
                b.getLocation().distanceToSqr(start)));
        return results;
    }

    /**
     * 目标判定箱。
     *
     * <p>MODDED 的移动靶补偿：服务器按目标当前位置判定，而客户端把实体延迟约 3 tick 渲染，
     * 打横向移动的目标时准星对的是"看到的位置"，会差出近一个身位（MC-310857）。
     * 这里把判定箱按目标最近 3 tick 的位移往回挪，等价于"打你看到的位置"。
     * 只对玩家出手生效，怪物 AI 不受影响。</p>
     */
    public static AABB compensatedTargetBox(Entity attacker, Entity target, float hitboxMargin) {
        AABB box = target.getBoundingBox();
        if (SpearRules.compensatesMovingTargets() && attacker instanceof Player) {
            box = box.move(getKnownMovement(target).scale(-MOVING_TARGET_COMPENSATION_TICKS));
        }
        return box.inflate(hitboxMargin);
    }

    /** 候选实体搜索框要多留的余量（补偿位移可能超出目标当前位置）。 */
    public static double movingTargetCompensation(Entity attacker) {
        return SpearRules.compensatesMovingTargets() && attacker instanceof Player
                ? MOVING_TARGET_COMPENSATION_TICKS : 0.0;
    }

    private static Vec3 getHeadLookAngle(Entity entity) {
        return calculateViewVector(entity.getXRot(), entity.getYHeadRot());
    }

    private static Vec3 calculateViewVector(float xRot, float yRot) {
        float f = xRot * ((float) Math.PI / 180F);
        float f1 = -yRot * ((float) Math.PI / 180F);
        float f2 = Mth.cos(f1);
        float f3 = Mth.sin(f1);
        float f4 = Mth.cos(f);
        float f5 = Mth.sin(f);
        return new Vec3(f3 * f4, -f5, f2 * f4);
    }

    private static BlockHitResult clipIncludingBorder(ClipContext ctx, Level level) {
        BlockHitResult result = level.clip(ctx);
        WorldBorder border = level.getWorldBorder();
        if (border.isWithinBounds(BlockPos.containing(ctx.getFrom()))
                && !border.isWithinBounds(BlockPos.containing(result.getLocation()))) {
            Vec3 diff = result.getLocation().subtract(ctx.getFrom());
            Direction dir = getApproximateNearest((float) diff.x, (float) diff.y, (float) diff.z);
            Vec3 clamped = new Vec3(
                    Mth.clamp(result.getLocation().x, border.getMinX(), border.getMaxX() - 1.0E-5f),
                    result.getLocation().y,
                    Mth.clamp(result.getLocation().z, border.getMinZ(), border.getMaxZ() - 1.0E-5f));
            return new BlockHitResult(clamped, dir, BlockPos.containing(clamped), false);
        }
        return result;
    }

    private static Direction getApproximateNearest(float x, float y, float z) {
        Direction best = Direction.NORTH;
        float bestVal = Float.MIN_VALUE;
        for (Direction dir : Direction.values()) {
            float val = x * dir.getStepX() + y * dir.getStepY() + z * dir.getStepZ();
            if (val > bestVal) {
                bestVal = val;
                best = dir;
            }
        }
        return best;
    }

    // ========== Lunge ==========

    public static void jerotesLungeForwardMaybe(LivingEntity user) {
        if (!(user.getMainHandItem().getItem() instanceof SpearItem)) {
            return;
        }
        ItemStack stack = user.getMainHandItem();
        int lungeLevel = EnchantmentHelper.getItemEnchantmentLevel(SpearEnchantments.LUNGE.get(), stack);

        if (lungeLevel <= 0) {
            return;
        }
        // 饥饿门槛：JAVA（原版）<6 就禁用；MODDED 饥饿值 ≤7 禁用。
        if (user instanceof Player player && SpearRules.lungeBlockedByHunger(player.getFoodData().getFoodLevel())) {
            return;
        }
        if (user.isPassenger() || user.isFallFlying() || user.isInWater()) {
            return;
        }

        if (stack.isDamageableItem() && user instanceof Player) {
            stack.hurtAndBreak(1, user, e -> e.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
        if (user instanceof Player player) {
            player.causeFoodExhaustion(4.0f * lungeLevel);
        }

        rushAttack(user, SpearRules.lungeStrength() * lungeLevel);

        SoundEvent sound = SpearSounds.ITEM_SPEAR_LUNGE_1.get();
        if (lungeLevel > 1) {
            sound = SpearSounds.ITEM_SPEAR_LUNGE_2.get();
        }
        if (lungeLevel > 2) {
            sound = SpearSounds.ITEM_SPEAR_LUNGE_3.get();
        }
        if (user.level().isClientSide()) {
            user.level().playLocalSound(user.getX(), user.getY(), user.getZ(),
                    sound, user.getSoundSource(), 1.0F, 1.0F, false);
        } else {
            user.level().playSound(user instanceof Player player ? player : null,
                    user.getX(), user.getY(), user.getZ(), sound, user.getSoundSource(), 1.0F, 1.0F);
        }
    }

    public static boolean rushAttack(LivingEntity user, float strength) {
        Vec3 look = user.getLookAngle();
        user.push(look.x * strength, 0.0D, look.z * strength);
        return true;
    }

    // ========== 附魔 ==========

    @Override
    public boolean isEnchantable(ItemStack stack) { return true; }

    /**
     * 复刻 1.21 数据包里的可附魔范围。
     *
     * <p>1.21 上矛能被锋利/亡灵杀手/节肢杀手/击退/火焰附加/抢夺/耐久/经验修补附上，
     * 靠的是 {@code data/minecraft/tags/item/enchantable/*.json}；1.20.1 没有这套标签，
     * 适用范围硬编码在 {@link net.minecraft.world.item.enchantment.EnchantmentCategory} 里
     * （原版 WEAPON 只认 SwordItem），所以这里用 Forge 的物品侧钩子补回来 ——
     * 附魔台与铁砧都会经过它。</p>
     */
    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) {
        return SpearEnchantments.supportsVanilla(enchantment)
                || super.canApplyAtEnchantingTable(stack, enchantment);
    }

    @Override
    public int getEnchantmentValue() { return getSpearEnchantmentValue(); }

    @Override
    public boolean isValidRepairItem(ItemStack stack, ItemStack repairCandidate) {
        return canRepair(stack, repairCandidate);
    }

    // ========== 工具类 ==========

    public static final class SlotUtil {
        public static EquipmentSlot slotForHand(LivingEntity user, InteractionHand hand) {
            return hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
        }
    }
}
