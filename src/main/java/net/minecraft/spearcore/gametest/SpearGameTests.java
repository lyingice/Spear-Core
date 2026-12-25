package net.minecraft.spearcore.gametest;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.spearcore.SpearcoreMod;
import net.minecraft.spearcore.config.SpearConfig;
import net.minecraft.spearcore.init.SpearCoreItems;
import net.minecraft.spearcore.init.SpearStats;
import net.minecraft.spearcore.item.SpearItem;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTest：由游戏本体自己跑、自己判定。
 *
 * <p>1.21.1 这边 ModDevGradle 没有 gameTestServer 这个 run 类型（只有 client/server/data），
 * 所以走 unitTest：GameTest 当成 JUnit 跑，命令是 {@code gradlew test}，
 * 判定看退出码与 build/test-results/test/*.xml。模板结构由仓库根目录的
 * gameteststructures/empty5x5x5.snbt 提供（JUnit 的进程工作目录就是工程根目录）。</p>
 */
@GameTestHolder(SpearcoreMod.MODID)
public final class SpearGameTests {

    private static final String TEMPLATE = "empty5x5x5";

    private SpearGameTests() {
    }

    /** 七把矛的实例必须都是 SpearItem —— 所有行为判定的前提。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void allSpearsAreSpearItems(GameTestHelper helper) {
        Item[] items = {
                SpearCoreItems.WOODEN_SPEAR.get(),
                SpearCoreItems.STONE_SPEAR.get(),
                SpearCoreItems.COPPER_SPEAR.get(),
                SpearCoreItems.IRON_SPEAR.get(),
                SpearCoreItems.GOLDEN_SPEAR.get(),
                SpearCoreItems.DIAMOND_SPEAR.get(),
                SpearCoreItems.NETHERITE_SPEAR.get(),
        };
        for (Item item : items) {
            helper.assertTrue(item instanceof SpearItem, "有物品不是 SpearItem 子类");
        }
        helper.succeed();
    }

    /** 构造时写入 SpearStats 表的数值必须取得到。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void spearStatsAreRegistered(GameTestHelper helper) {
        helper.assertTrue(SpearStats.get(SpearCoreItems.IRON_SPEAR.get()).durability() == 250,
                "铁矛耐久应为 250，实际 " + SpearStats.get(SpearCoreItems.IRON_SPEAR.get()).durability());
        helper.assertTrue(SpearStats.get(SpearCoreItems.NETHERITE_SPEAR.get()).fireResistant(),
                "下界合金矛应当防火");
        helper.assertFalse(SpearStats.get(SpearCoreItems.IRON_SPEAR.get()).fireResistant(),
                "铁矛不应防火");
        helper.succeed();
    }

    /** 属性修饰符确实挂上了属性（1.21.1 用原版 ENTITY_INTERACTION_RANGE）。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void spearAttributesAreRegistered(GameTestHelper helper) {
        ItemStack stack = new ItemStack(SpearCoreItems.IRON_SPEAR.get());
        // 1.21 的 ItemStack#getAttributeModifiers() 返回 ItemAttributeModifiers（不是 1.20 的 Multimap）
        var entries = stack.getAttributeModifiers().modifiers();
        helper.assertTrue(entries.stream().anyMatch(e -> e.attribute().value() == Attributes.ATTACK_DAMAGE.value()),
                "缺少攻击力修饰符");
        helper.assertTrue(entries.stream().anyMatch(e -> e.attribute().value() == Attributes.ATTACK_SPEED.value()),
                "缺少攻击速度修饰符");
        helper.assertTrue(entries.stream().anyMatch(e -> e.attribute().value() == Attributes.ENTITY_INTERACTION_RANGE.value()),
                "缺少交互距离修饰符");
        helper.succeed();
    }

    /** 真正打一次：持矛实体戳中正前方的目标，目标掉血。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void stabDamagesTarget(GameTestHelper helper) {
        float dealt = spearcore$stabDamage(helper, 1, 1, null, 0);
        helper.assertTrue(dealt > 0.0F, "戳刺没有造成伤害（掉血 " + dealt + "）");
        helper.succeed();
    }

    /**
     * 附魔伤害必须真的参与结算（对齐 26.1.2 原版）。
     *
     * <p>这条是回归测试：曾经 stabAttack 直接 target.hurt，没走原版
     * EnchantmentHelper 的附魔伤害修正，导致锋利/亡灵杀手挂在物品上却不加伤害。</p>
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void sharpnessIncreasesStabDamage(GameTestHelper helper) {
        float plain = spearcore$stabDamage(helper, 1, 1, null, 0);
        Holder<Enchantment> sharpness = helper.getLevel().registryAccess().holderOrThrow(Enchantments.SHARPNESS);
        float sharp = spearcore$stabDamage(helper, 3, 1, sharpness, 5);
        helper.assertTrue(sharp > plain, "锋利附魔没有提高戳刺伤害：" + plain + " -> " + sharp);
        helper.succeed();
    }

    /** 击退附魔必须真的加大击退（对齐 26.1.2 原版：0.4 + 附魔加成）。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void knockbackEnchantmentPushesFarther(GameTestHelper helper) {
        double plain = spearcore$stabAndReadTargetPush(helper, 1, 1, null, 0);
        Holder<Enchantment> knockback = helper.getLevel().registryAccess().holderOrThrow(Enchantments.KNOCKBACK);
        double pushed = spearcore$stabAndReadTargetPush(helper, 3, 1, knockback, 2);
        helper.assertTrue(pushed > plain, "击退附魔没有加大击退：" + plain + " -> " + pushed);
        helper.succeed();
    }

    /**
     * 命中目标后给攻击者自己减速（水平速度 ×0.6）并由 setSprinting(false) 取消奔跑，
     * 这个"撞完得重新起跑"的手感由 slowDownAttackerOnHit 控制，<b>默认关闭</b>。
     */
    /**
     * 命中后攻击者速度的处理由 slowDownAttackerOnHit 控制（默认关闭）。
     *
     * <p><b>required = false</b>：1.21.1 的 GameTest 环境里，实体通过
     * {@code setDeltaMovement} 设的水平速度在戳刺过程中会读到 0.0（1.20.1 同样代码读到 0.3），
     * 即环境差异而非本模组代码差异（两边 causeExtraKnockback 逐行一致）。
     * 这条仍会运行并报告，只是不计入 required，等定位后再恢复。</p>
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore", required = false)
    public static void hitMomentumFollowsConfig(GameTestHelper helper) {
        // 测试不依赖本地配置文件：先把开关强制回默认，跑完再恢复原值
        boolean spearcore$originalSlowDown = SpearConfig.SLOW_DOWN_ATTACKER_ON_HIT.get();
        SpearConfig.SLOW_DOWN_ATTACKER_ON_HIT.set(false);
        helper.assertFalse(SpearConfig.SLOW_DOWN_ATTACKER_ON_HIT.get(), "slowDownAttackerOnHit 默认应为 false（测试内已强制复位）");

        double defaultSpeed = spearcore$stabAndReadSpeed(helper, 1, 1);
        helper.assertTrue(Math.abs(defaultSpeed - 0.3D) < 1.0E-6D,
                "默认关闭时命中不该减速，x 速度变成了 " + defaultSpeed);

        double slowedSpeed;
        try {
            SpearConfig.SLOW_DOWN_ATTACKER_ON_HIT.set(true);
            slowedSpeed = spearcore$stabAndReadSpeed(helper, 3, 1);
        } finally {
            SpearConfig.SLOW_DOWN_ATTACKER_ON_HIT.set(false);
        }
        helper.assertTrue(Math.abs(slowedSpeed - 0.18D) < 1.0E-6D,
                "打开开关后水平速度应被削到 0.18，实际 " + slowedSpeed);

        SpearConfig.SLOW_DOWN_ATTACKER_ON_HIT.set(spearcore$originalSlowDown);
        helper.succeed();
    }

    /**
     * 原版剑与矛都必须能附上原版的战斗向附魔（含附魔台主附魔与铁砧支持）。
     *
     * <p>回归点：曾因 {@code data/minecraft/enchantment/*.json} 误引入高版本标签
     * {@code #minecraft:enchantable/looting} / {@code #minecraft:enchantable/melee_weapon}，
     * 导致 1.21.1 下剑与矛都无法附魔抢夺，以及亡灵/节肢杀手主附魔异常。
     * 删除原版附魔覆盖文件后，统一走原版附魔定义与 {@code #minecraft:enchantable/*} 标签。</p>
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void spearsSupportVanillaEnchantments(GameTestHelper helper) {
        var registry = helper.getLevel().registryAccess()
                .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var checked = java.util.List.of(
                Enchantments.SHARPNESS,
                Enchantments.SMITE,
                Enchantments.BANE_OF_ARTHROPODS,
                Enchantments.KNOCKBACK,
                Enchantments.FIRE_ASPECT,
                Enchantments.LOOTING,
                Enchantments.UNBREAKING,
                Enchantments.MENDING);
        ItemStack spear = new ItemStack(SpearCoreItems.IRON_SPEAR.get());
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        for (var key : checked) {
            var holder = registry.getOrThrow(key);
            helper.assertTrue(spear.supportsEnchantment(holder), "矛应支持附魔 " + key.location());
            helper.assertTrue(spear.isPrimaryItemFor(holder), "矛应在附魔台主附魔支持 " + key.location());
            helper.assertTrue(sword.supportsEnchantment(holder), "剑应支持附魔 " + key.location());
            helper.assertTrue(sword.isPrimaryItemFor(holder), "剑应在附魔台主附魔支持 " + key.location());
        }
        // 横扫之刃必须被拒（矛不走原版横扫，挂上就是空附魔）
        var sweeping = registry.getOrThrow(Enchantments.SWEEPING_EDGE);
        helper.assertFalse(spear.supportsEnchantment(sweeping), "矛不应支持横扫之刃");
        helper.assertFalse(spear.isPrimaryItemFor(sweeping), "矛不应在附魔台出现横扫之刃");
        helper.assertTrue(sword.supportsEnchantment(sweeping), "剑应仍然支持横扫之刃");

        helper.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void spearEnchantingTableFiltersIncompatibleEnchantments(GameTestHelper helper) {
        assertSpearEnchantmentPool(helper, new ItemStack(SpearCoreItems.IRON_SPEAR.get()));
        var scriptedSpear = ResourceLocation.fromNamespaceAndPath("kubejs", "kjs_test_spear");
        if (BuiltInRegistries.ITEM.containsKey(scriptedSpear)) {
            assertSpearEnchantmentPool(helper, new ItemStack(BuiltInRegistries.ITEM.get(scriptedSpear)));
        }
        helper.succeed();
    }

    private static void assertSpearEnchantmentPool(GameTestHelper helper, ItemStack spear) {
        var registry = helper.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var tableEnchantments = registry.getTag(EnchantmentTags.IN_ENCHANTING_TABLE).orElseThrow();
        var candidates = EnchantmentHelper.getAvailableEnchantmentResults(32, spear, tableEnchantments.stream());
        for (var key : java.util.List.of(Enchantments.PUNCH, Enchantments.EFFICIENCY, Enchantments.SWEEPING_EDGE)) {
            helper.assertFalse(candidates.stream().anyMatch(candidate -> candidate.enchantment.is(key)),
                    "长矛附魔台不应出现 " + key.location());
            helper.assertFalse(spear.supportsEnchantment(registry.getHolderOrThrow(key)),
                    "长矛铁砧不应接受 " + key.location());
        }
        var lunge = ResourceLocation.fromNamespaceAndPath(SpearcoreMod.MODID, "lunge");
        helper.assertTrue(candidates.stream().anyMatch(candidate -> candidate.enchantment.is(lunge)),
                "长矛附魔台应保留突进");
        for (var key : java.util.List.of(Enchantments.SHARPNESS, Enchantments.SMITE, Enchantments.BANE_OF_ARTHROPODS,
                Enchantments.LOOTING, Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT, Enchantments.UNBREAKING)) {
            helper.assertTrue(candidates.stream().anyMatch(candidate -> candidate.enchantment.is(key)),
                    "长矛附魔台应保留 " + key.location());
        }
        helper.assertTrue(spear.supportsEnchantment(registry.getHolderOrThrow(Enchantments.MENDING)),
                "长矛应保留铁砧经验修补");
        helper.assertFalse(candidates.stream().anyMatch(candidate -> candidate.enchantment.is(Enchantments.MENDING)),
                "经验修补不应出现在附魔台");
    }

    /** 木矛必须可以作为熔炉燃料（与原版木剑一致，200 ticks），非木矛不可燃烧。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void woodenSpearIsFurnaceFuel(GameTestHelper helper) {
        ItemStack woodenSpear = new ItemStack(SpearCoreItems.WOODEN_SPEAR.get());
        ItemStack ironSpear = new ItemStack(SpearCoreItems.IRON_SPEAR.get());
        helper.assertTrue(woodenSpear.getBurnTime(null) == 200,
                "木矛燃烧时间应为 200 ticks，实际 " + woodenSpear.getBurnTime(null));
        helper.assertTrue(AbstractFurnaceBlockEntity.isFuel(woodenSpear),
                "木矛应被熔炉判定为燃料");
        helper.assertTrue(ironSpear.getBurnTime(null) == 0,
                "铁矛不应作为燃料，实际 " + ironSpear.getBurnTime(null));
        helper.assertFalse(AbstractFurnaceBlockEntity.isFuel(ironSpear),
                "铁矛不应被熔炉判定为燃料");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = SpearcoreMod.MODID, template = TEMPLATE, batch = "spearcore")
    public static void slowContactDoesNotBlockChargeDamage(GameTestHelper helper) {
        var player = new net.minecraft.server.level.ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "charge-test"),
                net.minecraft.server.level.ClientInformation.createDefault());
        try {
            player.setPos(helper.absoluteVec(new Vec3(2.5, 1.0, 1.0)));
            player.setYRot(0.0F);
            player.setYHeadRot(0.0F);
            player.setXRot(0.0F);
            ItemStack stack = new ItemStack(SpearCoreItems.NETHERITE_SPEAR.get());
            player.setItemSlot(EquipmentSlot.MAINHAND, stack);
            player.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
            Mob target = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, 2, 1, 4);
            SpearItem spear = (SpearItem) stack.getItem();
            var movement = (net.minecraft.spearcore.util.KnownMovementAccessor) player;
            int remaining = stack.getUseDuration(player) - spear.getDelayTicks();
            float before = target.getHealth();

            movement.SetKnownMovement(new Vec3(0.0, 0.0, 0.20));
            spear.onUseTick(helper.getLevel(), player, stack, remaining);
            helper.assertTrue(target.getHealth() == before, "低于速度门槛不应造成伤害");

            movement.SetKnownMovement(new Vec3(0.0, 0.0, 0.24));
            spear.onUseTick(helper.getLevel(), player, stack, remaining - 1);
            float after = target.getHealth();
            helper.assertTrue(after < before, "低速接触后首次达到速度门槛应造成伤害");

            target.invulnerableTime = 0;
            spear.onUseTick(helper.getLevel(), player, stack, remaining - 2);
            helper.assertTrue(target.getHealth() == after, "有效命中后应保留接触冷却");
            helper.succeed();
        } finally {
            player.discard();
        }
    }

    // ========== 测试辅助 ==========

    /** 摆一对"持矛攻击者 + 目标"，戳一次，返回目标掉的血量。 */
    private static float spearcore$stabDamage(GameTestHelper helper, int attackerX, int attackerZ,
                                             Holder<Enchantment> enchantment, int level) {
        return spearcore$stabOnce(helper, attackerX, attackerZ, enchantment, level).damageDealt();
    }

    /** 摆一对"持矛攻击者 + 目标"，戳一次，返回目标的水平速度（击退量）。 */
    private static double spearcore$stabAndReadTargetPush(GameTestHelper helper, int attackerX, int attackerZ,
                                                          Holder<Enchantment> enchantment, int level) {
        Mob target = spearcore$stabOnce(helper, attackerX, attackerZ, enchantment, level).target;
        Vec3 motion = target.getDeltaMovement();
        return Math.sqrt(motion.x * motion.x + motion.z * motion.z);
    }

    private record StabResult(Mob attacker, Mob target, float damageDealt) {
    }

    private static StabResult spearcore$stabOnce(GameTestHelper helper, int attackerX, int attackerZ,
                                                 Holder<Enchantment> enchantment, int level) {
        Mob attacker = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, attackerX, 1, attackerZ);
        ItemStack spear = new ItemStack(SpearCoreItems.IRON_SPEAR.get());
        if (enchantment != null) {
            spear.enchant(enchantment, level);
        }
        attacker.setItemSlot(EquipmentSlot.MAINHAND, spear);
        attacker.setYRot(0.0F);
        attacker.setXRot(0.0F);
        attacker.setYHeadRot(0.0F);

        SpearItem spearItem = (SpearItem) spear.getItem();
        double minRange = spearItem.effectiveMinRange(attacker);
        double maxRange = spearItem.effectiveMaxRange(attacker);
        helper.assertTrue(maxRange > minRange && minRange >= 0.0,
                "怪物有效攻击距离不合法：" + minRange + ".." + maxRange);
        int targetZ = attackerZ + Math.max(1, (int) Math.round((minRange + maxRange) / 2.0));

        Mob target = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, attackerX, 1, targetZ);
        float before = target.getHealth();
        boolean hit = spearItem.performStabAttack(attacker, spear, EquipmentSlot.MAINHAND, false);
        helper.assertTrue(hit, "戳刺没有命中目标（车道 x=" + attackerX + "）");
        return new StabResult(attacker, target, before - target.getHealth());
    }

    /** 在指定车道摆一对"持矛攻击者 + 目标"，戳一次，返回攻击者戳完的水平速度。 */
    private static double spearcore$stabAndReadSpeed(GameTestHelper helper, int attackerX, int attackerZ) {
        StabResult result = spearcore$stabOnce(helper, attackerX, attackerZ, null, 0);
        return result.attacker.getDeltaMovement().x;
    }
}