package net.minecraft.spearcore.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.spearcore.client.animation.SpearAnimations;
import net.minecraft.spearcore.item.SpearItem;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
    @Inject(method = "poseRightArm", at = @At("HEAD"), cancellable = true)
    private void spearcore$poseRightArm(LivingEntity entity, CallbackInfo ci) {
        if (spearcore$poseSpearArm(entity, HumanoidArm.RIGHT)) ci.cancel();
    }

    @Inject(method = "poseLeftArm", at = @At("HEAD"), cancellable = true)
    private void spearcore$poseLeftArm(LivingEntity entity, CallbackInfo ci) {
        if (spearcore$poseSpearArm(entity, HumanoidArm.LEFT)) ci.cancel();
    }

    @Unique
    private boolean spearcore$poseSpearArm(LivingEntity entity, HumanoidArm side) {
        InteractionHand hand = side == entity.getMainArm() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (!(entity.getItemInHand(hand).getItem() instanceof SpearItem spear)) return false;
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        ModelPart arm = side == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        float useTicks = entity.isUsingItem() && entity.getUsedItemHand() == hand ? entity.getTicksUsingItem() : 0;
        SpearAnimations.thirdPersonHandUse(arm, model.head, side == HumanoidArm.RIGHT, spear, model, entity, useTicks);
        return true;
    }

    @Inject(method = "setupAttackAnimation", at = @At("HEAD"), cancellable = true)
    private void spearcore$applyStabInsteadOfWhack(LivingEntity entity, float ageInTicks, CallbackInfo ci) {
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        float attackTime = model.attackTime;
        InteractionHand hand = entity.swingingArm == InteractionHand.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (attackTime <= 0.0F || !(entity.getItemInHand(hand).getItem() instanceof SpearItem)) return;

        HumanoidArm side = hand == InteractionHand.MAIN_HAND ? entity.getMainArm() : entity.getMainArm().getOpposite();
        model.body.yRot = Mth.sin(Mth.sqrt(attackTime) * (float) (Math.PI * 2.0)) * 0.2F;
        if (side == HumanoidArm.LEFT) model.body.yRot *= -1.0F;
        model.rightArm.z = Mth.sin(model.body.yRot) * 5.0F;
        model.rightArm.x = -Mth.cos(model.body.yRot) * 5.0F;
        model.leftArm.z = -Mth.sin(model.body.yRot) * 5.0F;
        model.leftArm.x = Mth.cos(model.body.yRot) * 5.0F;
        model.rightArm.yRot += model.body.yRot;
        model.leftArm.yRot += model.body.yRot;
        model.leftArm.xRot += model.body.yRot;
        SpearAnimations.thirdPersonAttackHand(model, side == HumanoidArm.RIGHT ? model.rightArm : model.leftArm, attackTime);
        ci.cancel();
    }
}
