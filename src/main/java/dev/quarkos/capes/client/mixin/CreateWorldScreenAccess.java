package dev.quarkos.capes.client.mixin;

import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invokes {@code onCreate}, which is private on the create-world screen. */
@Mixin(CreateWorldScreen.class)
public interface CreateWorldScreenAccess {
    @Invoker("onCreate")
    void quarkos$onCreate();
}
