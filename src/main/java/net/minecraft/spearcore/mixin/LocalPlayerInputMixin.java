package net.minecraft.spearcore.mixin;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.spearcore.item.SpearItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 举矛时取消原版"正在使用物品 → 移动输入 ×0.2"的减速，并允许举矛起跑。
 *
 * <p><b>减速：为什么是 @ModifyConstant</b>
 * 1.21.1 那边用 MixinExtras 的 {@code @WrapOperation}，但 1.20.1 的 Forge 不自带 MixinExtras，
 * 三种内嵌方式实测全都会炸（FG6 jarJar 不产出、shading 撞模块、删元数据触发 FML no existing paths），
 * 所以这里保留"改常量 + 提高 priority"的写法。已知代价见下面 issue #3。</p>
 *
 * <p><b>issue #3 风险（已知问题）：</b>{@code @ModifyConstant} 对同一条常量只允许一个模组生效。
 * 若别的模组也对 aiStep 的 0.2F 做 {@code @ModifyConstant}（例如 Tensura），对方会扫不到目标并抛
 * {@code InjectionError} 导致启动崩溃 —— 与 priority 无关。</p>
 *
 * <p><b>require = 0：</b>常量被别人改掉时静默失效不崩，疾跑仍由 {@code SpearSprintHandler} 兜底。</p>
 */
@Mixin(value = LocalPlayer.class, priority = 2000)
public class LocalPlayerInputMixin {

    @ModifyConstant(method = "aiStep", constant = @Constant(floatValue = 0.2F), require = 0)
    private float spearcore$disableUseItemSlowdownForSpear(float original) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        return spearcore$isUsingSpear(self) ? 1.0F : original;
    }

    /**
     * 举矛时允许起跑。原版那个分支里还有一句 sprintTriggerTime = 0，
     * 它让双击 W / 按冲刺键都起不了跑。这里在源头放行（不依赖 MixinExtras）。
     */
    @Inject(method = "canStartSprinting", at = @At("HEAD"), cancellable = true, require = 0)
    private void spearcore$allowSprintWhileUsingSpear(CallbackInfoReturnable<Boolean> cir) {
        if (spearcore$isUsingSpear((LocalPlayer) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    private static boolean spearcore$isUsingSpear(LocalPlayer player) {
        return player.isUsingItem()
                && !player.getUseItem().isEmpty()
                && player.getUseItem().getItem() instanceof SpearItem;
    }
}
