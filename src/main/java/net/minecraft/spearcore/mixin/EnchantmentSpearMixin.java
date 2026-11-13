package net.minecraft.spearcore.mixin;

import net.minecraft.spearcore.init.SpearEnchantments;
import net.minecraft.spearcore.item.SpearItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让矛能附上原版战斗向附魔。
 *
 * <p>vanilla 在 1.21 用 {@code #minecraft:enchantable/*} 标签判定，
 * 我们在数据包里也补了标签，但「抢夺」实测仍不通过（同标签的「击退」却通过）。
 * 这里直接接管 {@code Enchantment.canEnchant}，命中白名单就放行，稳定可控。</p>
 */
@Mixin(Enchantment.class)
public class EnchantmentSpearMixin {

    @Inject(method = "canEnchant", at = @At("HEAD"), cancellable = true)
    private void spearcore$allowSpear(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (stack.getItem() instanceof SpearItem
                && SpearEnchantments.supports((Enchantment) (Object) this)) {
            cir.setReturnValue(true);
        }
    }
}
