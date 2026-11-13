package net.minecraft.spearcore.init;

import java.util.Set;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * 矛允许的原版附魔白名单。
 *
 * <p>1.21 的附魔是数据驱动注册表（{@code Registries.ENCHANTMENT}），实例上拿不到 id，
 * 所以这里用描述翻译键判断 —— 原版键固定为 {@code enchantment.minecraft.<name>}。</p>
 *
 * <p>背景：附魔门槛本来靠 {@code #minecraft:enchantable/*} 标签，我们也在数据包里补了，
 * 但实测「抢夺」运行时仍判为不支持（同一标签的「击退」却通过），性质不明的数据覆盖行为。
 * 因此加一层 {@code EnchantmentSpearMixin} 兜底，命中白名单直接放行。</p>
 */
public final class SpearEnchantments {

    private static final Set<String> SUPPORTED = Set.of(
            "enchantment.minecraft.sharpness",
            "enchantment.minecraft.smite",
            "enchantment.minecraft.bane_of_arthropods",
            "enchantment.minecraft.knockback",
            "enchantment.minecraft.fire_aspect",
            "enchantment.minecraft.looting",
            "enchantment.minecraft.unbreaking",
            "enchantment.minecraft.mending");

    private SpearEnchantments() {
    }

    public static boolean supports(Enchantment enchantment) {
        return SUPPORTED.contains(enchantment.description().getString());
    }
}
