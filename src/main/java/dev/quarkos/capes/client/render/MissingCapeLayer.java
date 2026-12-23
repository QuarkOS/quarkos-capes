package dev.quarkos.capes.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.quarkos.capes.client.McBridge;
import dev.quarkos.capes.client.mixin.LivingEntityRendererAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelPart;
//? if <1.21.11 {
/*import net.minecraft.client.renderer.MultiBufferSource;
*///?} else {
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
//?}
//? if <1.21.2 {
/*import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
*///?} else if <1.21.11 {
/*import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.world.entity.Pose;
*///?}

/**
 * Draws the selected cape when another mod has taken the vanilla cape layer off the renderer.
 * While that layer is still there, {@link dev.quarkos.capes.client.mixin.CapeLayerMixin} owns the draw.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class MissingCapeLayer extends RenderLayer {
    private final LivingEntityRenderer owner;
    //? if >=1.21.11 {
    private final EquipmentAssetManager equipmentAssets;

    public MissingCapeLayer(LivingEntityRenderer owner) {
        this(owner, null);
    }

    public MissingCapeLayer(LivingEntityRenderer owner, EquipmentAssetManager equipmentAssets) {
        super(owner);
        this.owner = owner;
        this.equipmentAssets = equipmentAssets;
    }

    private boolean hasLayer(ItemStack stack, EquipmentClientInfo.LayerType type) {
        if (equipmentAssets == null || stack == null) {
            return false;
        }
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null || equippable.assetId().isEmpty()) {
            return false;
        }
        EquipmentClientInfo info = equipmentAssets.get(equippable.assetId().get());
        return info != null && !info.getLayers(type).isEmpty();
    }
    //?} else {
    /*public MissingCapeLayer(LivingEntityRenderer owner) {
        super(owner);
        this.owner = owner;
    }
    *///?}

    private boolean vanillaCapePresent() {
        for (Object layer : ((LivingEntityRendererAccess) owner).quarkos$layers()) {
            if (layer instanceof CapeLayer) {
                return true;
            }
        }
        return false;
    }

    //? if <1.21.2 {
    /*@Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, Entity entity, float limbSwing, float limbSwingAmount, float partial, float age, float yaw, float pitch) {
        if (vanillaCapePresent() || !(entity instanceof AbstractClientPlayer player)) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        boolean local = client.player == player;
        boolean preview = CapeRenderPass.guiDepth > 0 || CapeBook.renderingPreview;
        if (!CapeRenderPass.allowed(preview,
                client.getCameraEntity() == player, client.options.getCameraType().isFirstPerson(), CapeRenderPass.shadow())) {
            return;
        }
        if (!CapeRenderPass.visible(player.isInvisible(), player.isSpectator(), player.isSleeping(),
                player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(net.minecraft.world.item.Items.ELYTRA),
                local, client.options.isModelPartEnabled(PlayerModelPart.CAPE), player.isModelPartShown(PlayerModelPart.CAPE))) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        //? if <1.21 {
        Identifier vanilla = player.getCloakTextureLocation();
        //?} else {
        Identifier vanilla = player.getSkin() == null ? null : player.getSkin().capeTexture();
        //?}
        CapeBook.Choice choice = CapeDraw.resolve(player.getUUID(), local, vanilla);
        if (choice.kind() == CapeBook.Kind.NONE || choice.texture() == null) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        if (local) {
            CapeLayerWatch.local(choice.texture());
        }
        pose.pushPose();
        pose.translate(0.0F, player.isCrouching() && choice.kind() == CapeBook.Kind.CLOTH ? 0.2F : 0.0F,
                player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty() ? 0.0F : 0.0625F);
        var consumer = buffers.getBuffer(McBridge.cutout(choice.texture(), choice.kind()));
        CapeDraw.emit(pose, consumer, preview ? 15728880 : light, player, choice, preview, partial);
        pose.popPose();
    }
    *///?} else if <1.21.11 {
    /*@Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, EntityRenderState state, float yRot, float xRot) {
        if (vanillaCapePresent() || !(state instanceof PlayerRenderState player)) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        boolean local = client.player != null && client.player.getId() == player.id;
        boolean preview = CapeRenderPass.guiDepth > 0 || CapeBook.renderingPreview;
        if (!CapeRenderPass.allowed(preview,
                client.getCameraEntity() != null && client.getCameraEntity().getId() == player.id,
                client.options.getCameraType().isFirstPerson(), CapeRenderPass.shadow())) {
            return;
        }
        if (!CapeRenderPass.visible(player.isInvisible, player.isSpectator, player.hasPose(Pose.SLEEPING),
                player.chestEquipment.is(net.minecraft.world.item.Items.ELYTRA),
                local, client.options.isModelPartEnabled(PlayerModelPart.CAPE), player.showCape)) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        PlayerFacts.Fact fact = PlayerFacts.byEntity(player.id);
        java.util.UUID id = fact != null ? fact.id() : (local ? client.player.getUUID() : null);
        if (id == null) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        Identifier vanilla = player.skin == null ? null : player.skin.capeTexture();
        CapeBook.Choice choice = CapeDraw.resolve(id, local, vanilla);
        if (choice.kind() == CapeBook.Kind.NONE || choice.texture() == null) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        if (local) {
            CapeLayerWatch.local(choice.texture());
        }
        int bright = preview ? 15728880 : light;
        pose.pushPose();
        pose.translate(0.0F, player.isCrouching ? 0.2F : 0.0F, player.chestEquipment.isEmpty() ? 0.0F : 0.0625F);
        var consumer = buffers.getBuffer(McBridge.cutout(choice.texture(), choice.kind()));
        CapeDraw.emit(pose, consumer, bright, id, choice, preview, McBridge.playerPartialTick(),
                player.capeLean, player.capeFlap, player.capeLean2, player.isFallFlying);
        pose.popPose();
    }
    *///?} else {
    @Override
    public void submit(PoseStack pose, SubmitNodeCollector collector, int light, EntityRenderState state, float yRot, float xRot) {
        if (vanillaCapePresent() || !(state instanceof AvatarRenderState avatar)) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        boolean local = client.player != null && client.player.getId() == avatar.id;
        boolean preview = CapeRenderPass.guiDepth > 0 || avatar == CapeBook.previewState;
        if (!CapeRenderPass.allowed(preview,
                client.getCameraEntity() != null && client.getCameraEntity().getId() == avatar.id,
                client.options.getCameraType().isFirstPerson(), CapeRenderPass.shadow())) {
            return;
        }
        if (!CapeRenderPass.visible(avatar.isInvisible, avatar.isSpectator, avatar.hasPose(Pose.SLEEPING),
                hasLayer(avatar.chestEquipment, EquipmentClientInfo.LayerType.WINGS),
                local, client.options.isModelPartEnabled(PlayerModelPart.CAPE), avatar.showCape)) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        PlayerFacts.Fact fact = PlayerFacts.byEntity(avatar.id);
        java.util.UUID id = fact != null ? fact.id() : (local ? client.player.getUUID() : null);
        if (id == null) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        Identifier vanilla = avatar.skin != null && avatar.skin.cape() != null ? avatar.skin.cape().texturePath() : null;
        CapeBook.Choice choice = CapeDraw.resolve(id, local, vanilla, preview);
        if (choice.kind() == CapeBook.Kind.NONE || choice.texture() == null) {
            if (local) CapeLayerWatch.hidden();
            return;
        }
        if (local) {
            CapeLayerWatch.local(choice.texture());
        }
        pose.pushPose();
        if (CapeRenderPass.chestArmorOffset(!avatar.chestEquipment.isEmpty(),
                hasLayer(avatar.chestEquipment, EquipmentClientInfo.LayerType.HUMANOID))) {
            pose.translate(0.0F, -0.053125F, 0.06875F);
        }
        if (owner.getModel() instanceof net.minecraft.client.model.player.PlayerModel model) model.body.translateAndRotate(pose);
        CapeDraw.submit(pose, collector, light, avatar, id, choice, preview);
        pose.popPose();
    }
    //?}
}
