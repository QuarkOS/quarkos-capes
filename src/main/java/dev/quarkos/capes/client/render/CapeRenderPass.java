package dev.quarkos.capes.client.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.BooleanSupplier;

/** GUI submission and feature execution share this scope, including deferred 1.21.11 previews. */
public final class CapeRenderPass {
    public static int guiDepth;
    private static final String[] IRIS_CLASSES = {
            "net.irisshaders.iris.api.v0.IrisApi",
            "net.coderbot.iris.api.v0.IrisApi"
    };
    private static final String OPTIFINE_CLASS = "net.optifine.shaders.Shaders";
    private static final BooleanSupplier SHADOW = probe(IRIS_CLASSES, OPTIFINE_CLASS);
    private CapeRenderPass() { }

    public static boolean allowed(boolean gui, boolean cameraEntity, boolean firstPerson, boolean shadow) {
        return gui || !cameraEntity || !firstPerson || shadow;
    }

    public static boolean worldDraw(boolean gui, boolean shadow) { return !gui && !shadow; }
    public static boolean shadow() { return SHADOW.getAsBoolean(); }

    static BooleanSupplier probe(String[] irisClasses, String optifineClass) {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (String name : irisClasses) {
            try {
                Class<?> api = Class.forName(name);
                Object instance = api.getMethod("getInstance").invoke(null);
                MethodHandle handle = lookup.findVirtual(api, "isRenderingShadowPass", MethodType.methodType(boolean.class))
                        .bindTo(instance);
                return () -> {
                    try {
                        return (boolean) handle.invokeExact();
                    } catch (Throwable ignored) {
                        return false;
                    }
                };
            } catch (ReflectiveOperationException | LinkageError ignored) { }
        }
        try {
            Class<?> shaders = Class.forName(optifineClass);
            MethodHandle getter = lookup.findStaticGetter(shaders, "isShadowPass", boolean.class);
            return () -> {
                try {
                    return (boolean) getter.invokeExact();
                } catch (Throwable ignored) {
                    return false;
                }
            };
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return () -> false;
        }
    }
}
