package dev.quarkos.capes.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.quarkos.capes.client.render.CapeRenderPass;
import org.spongepowered.asm.mixin.Mixin;
//? if <1.21.2 || (forge && <1.21.11) {
/*import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
*///?}
//? if >=1.21.11 || (!forge && >=1.21.2) {
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
//?}
//? if <1.21.6 {
/*import net.minecraft.client.gui.screens.inventory.InventoryScreen;

@Mixin(InventoryScreen.class)
*///?} else if >=26.1 {
/*import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

@Mixin(PictureInPictureRenderer.class)
*///?} else {
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.gui.render.state.pip.GuiEntityRenderState;
@Mixin(GuiEntityRenderer.class)
//?}
public class CapeGuiMixin {
    //? if <1.21.2 {
    /*@Redirect(method = "renderEntityInInventory", require = 0, at = @At(
            value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;runAsFancy(Ljava/lang/Runnable;)V"))
    private static void quarkosGui(Runnable render) {
        CapeRenderPass.inGui(() -> com.mojang.blaze3d.systems.RenderSystem.runAsFancy(render));
    }
    *///?} else if forge && <1.21.6 {
    /*@Redirect(method = "renderEntityInInventory(Lnet/minecraft/client/gui/GuiGraphics;FFFLorg/joml/Vector3f;Lorg/joml/Quaternionf;Lorg/joml/Quaternionf;Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawSpecial(Ljava/util/function/Consumer;)V"))
    private static void quarkosGui(net.minecraft.client.gui.GuiGraphics graphics,
                                   java.util.function.Consumer<net.minecraft.client.renderer.MultiBufferSource> render) {
        CapeRenderPass.inGui(() -> graphics.drawSpecial(render));
    }
    *///?} else if <1.21.6 {
    /*@WrapMethod(method = "renderEntityInInventory(Lnet/minecraft/client/gui/GuiGraphics;FFFLorg/joml/Vector3f;Lorg/joml/Quaternionf;Lorg/joml/Quaternionf;Lnet/minecraft/world/entity/LivingEntity;)V")
    private static void quarkosGui(net.minecraft.client.gui.GuiGraphics graphics, float x, float y, float size,
                                   org.joml.Vector3f translation, org.joml.Quaternionf pose, org.joml.Quaternionf camera,
                                   net.minecraft.world.entity.LivingEntity entity, Operation<Void> original) {
        CapeRenderPass.inGui(() -> original.call(graphics, x, y, size, translation, pose, camera, entity));
    }
    *///?} else if forge && <1.21.11 {
    /*@Redirect(method = "renderToTexture(Lnet/minecraft/client/gui/render/state/pip/GuiEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void quarkosGui(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher,
                            net.minecraft.client.renderer.entity.state.EntityRenderState state,
                            double x, double y, double z, PoseStack pose,
                            net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        CapeRenderPass.inGui(() -> dispatcher.render(state, x, y, z, pose, buffers, light));
    }
    *///?} else if >=26.1 {
    /*// The feature buffers are built after GuiEntityRenderer.renderToTexture returns.
    @WrapMethod(method = "prepare(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;Lnet/minecraft/client/renderer/state/gui/GuiRenderState;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;I)V")
    private void quarkosGui(PictureInPictureRenderState state, GuiRenderState gui,
                            FeatureRenderDispatcher features, int scale, Operation<Void> original) {
        if (!(state instanceof GuiEntityRenderState)) {
            original.call(state, gui, features, scale);
            return;
        }
        CapeRenderPass.inGui(() -> original.call(state, gui, features, scale));
    }
    *///?} else {
    @WrapMethod(method = "renderToTexture(Lnet/minecraft/client/gui/render/state/pip/GuiEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V")
    private void quarkosGui(GuiEntityRenderState state, PoseStack pose, Operation<Void> original) {
        CapeRenderPass.inGui(() -> original.call(state, pose));
    }
    //?}
}
