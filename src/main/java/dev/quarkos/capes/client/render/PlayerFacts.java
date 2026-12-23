package dev.quarkos.capes.client.render;

import dev.quarkos.capes.sim.CapeLift;
import dev.quarkos.capes.sim.WaveCloth;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class PlayerFacts {
    public static final class Fact {
        private final UUID id;
        private volatile String name;
        private int entityId;
        private boolean elytra;
        private boolean underwater;
        private boolean swimming;
        private boolean sneaking;
        private boolean sneakStarted;
        private boolean capePart;
        private float xRot;
        private float yRot;
        private float bodyYaw;
        private float turn;
        private int tickAge;
        private double x;
        private double y;
        private double z;
        private double px;
        private double py;
        private double pz;
        private float liftEarlier;
        private float liftPrevious;
        private float liftCurrent;
        private long stamp;

        public Fact(
                UUID id,
                String name,
                int entityId,
                boolean elytra,
                boolean underwater,
                boolean swimming,
                boolean sneaking,
                boolean sneakStarted,
                boolean capePart,
                float xRot,
                float yRot,
                float bodyYaw,
                float turn,
                int tickAge,
                double x,
                double y,
                double z,
                double px,
                double py,
                double pz,
                CapeLift capeLift
        ) {
            this.id = id;
            this.name = name;
            this.entityId = entityId;
            this.elytra = elytra;
            this.underwater = underwater;
            this.swimming = swimming;
            this.sneaking = sneaking;
            this.sneakStarted = sneakStarted;
            this.capePart = capePart;
            this.xRot = xRot;
            this.yRot = yRot;
            this.bodyYaw = bodyYaw;
            this.turn = turn;
            this.tickAge = tickAge;
            this.x = x;
            this.y = y;
            this.z = z;
            this.px = px;
            this.py = py;
            this.pz = pz;
            CapeLift lift = capeLift == null ? CapeLift.RESTING : capeLift;
            this.liftEarlier = lift.earlier();
            this.liftPrevious = lift.previous();
            this.liftCurrent = lift.current();
        }

        private Fact(UUID id) {
            this.id = id;
            this.liftEarlier = WaveCloth.REST_ANGLE_DEGREES;
            this.liftPrevious = WaveCloth.REST_ANGLE_DEGREES;
            this.liftCurrent = WaveCloth.REST_ANGLE_DEGREES;
        }

        private void update(
                int entityId,
                String name,
                boolean elytra,
                boolean underwater,
                boolean swimming,
                boolean sneaking,
                boolean capePart,
                float xRot,
                float yRot,
                float bodyYaw,
                int tickCount,
                double x,
                double y,
                double z,
                boolean reset,
                long tickStamp
        ) {
            if (reset) {
                this.name = name;
                this.entityId = entityId;
                this.liftEarlier = WaveCloth.REST_ANGLE_DEGREES;
                this.liftPrevious = WaveCloth.REST_ANGLE_DEGREES;
                this.liftCurrent = WaveCloth.REST_ANGLE_DEGREES;
                this.sneakStarted = sneaking;
                this.turn = 0f;
                this.px = x;
                this.py = y;
                this.pz = z;
            } else {
                if (tickCount != this.tickAge) {
                    float target = CapeLift.target(x - this.x, z - this.z);
                    this.liftEarlier = this.liftPrevious;
                    this.liftPrevious = this.liftCurrent;
                    this.liftCurrent = target;
                }
                this.sneakStarted = sneaking && !this.sneaking;
                this.turn = Mth.wrapDegrees(yRot - this.yRot);
                this.px = this.x;
                this.py = this.y;
                this.pz = this.z;
            }
            this.elytra = elytra;
            this.underwater = underwater;
            this.swimming = swimming;
            this.sneaking = sneaking;
            this.capePart = capePart;
            this.xRot = xRot;
            this.yRot = yRot;
            this.bodyYaw = bodyYaw;
            this.tickAge = tickCount;
            this.x = x;
            this.y = y;
            this.z = z;
            this.stamp = tickStamp;
        }

        public UUID id() { return id; }
        public String name() { return name; }
        public int entityId() { return entityId; }
        public boolean elytra() { return elytra; }
        public boolean underwater() { return underwater; }
        public boolean swimming() { return swimming; }
        public boolean sneaking() { return sneaking; }
        public boolean sneakStarted() { return sneakStarted; }
        public boolean capePart() { return capePart; }
        public float xRot() { return xRot; }
        public float yRot() { return yRot; }
        public float bodyYaw() { return bodyYaw; }
        public float turn() { return turn; }
        public int tickAge() { return tickAge; }
        public double x() { return x; }
        public double y() { return y; }
        public double z() { return z; }
        public double px() { return px; }
        public double py() { return py; }
        public double pz() { return pz; }
        public CapeLift capeLift() { return new CapeLift(liftEarlier, liftPrevious, liftCurrent); }
        public float capeLiftAt(float partial) { return CapeLift.at(liftEarlier, liftPrevious, liftCurrent, partial); }
    }

    private static final Map<UUID, Fact> BY_ID = new ConcurrentHashMap<>();
    private static final Map<Integer, UUID> ENTITY = new ConcurrentHashMap<>();

    private static Level previousLevel;
    private static long stamp;

    private PlayerFacts() {
    }

    public static void tick(Minecraft client) {
        if (client.level != previousLevel) {
            BY_ID.clear();
            ENTITY.clear();
            ClothSim.clear();
            CapeBook.clearPlayers();
            //? if dev_catalog {
            /*LabyWear.clear();
            *///?}
            previousLevel = client.level;
        }
        if (client.level == null) {
            return;
        }
        Level level = client.level;
        long tickStamp = beginTick();
        for (Player player : level.players()) {
            UUID uuid = player.getUUID();
            int entityId = player.getId();
            Fact existing = BY_ID.get(uuid);
            boolean respawned = existing == null || existing.entityId != entityId;
            String name = respawned ? player.getName().getString() : null;
            track(
                    existing,
                    uuid,
                    entityId,
                    name,
                    player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA),
                    player.isUnderWater(),
                    player.isSwimming(),
                    player.isCrouching(),
                    player.isModelPartShown(PlayerModelPart.CAPE),
                    player.getXRot(),
                    player.getYRot(),
                    player.yBodyRot,
                    player.tickCount,
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    tickStamp
            );
        }
        sweepDeparted(tickStamp, CapeBook::forget);
    }

    static long beginTick() {
        return ++stamp;
    }

    static Fact track(
            UUID uuid,
            int entityId,
            String name,
            boolean elytra,
            boolean underwater,
            boolean swimming,
            boolean sneaking,
            boolean capePart,
            float xRot,
            float yRot,
            float bodyYaw,
            int tickCount,
            double x,
            double y,
            double z,
            long tickStamp
    ) {
        return track(BY_ID.get(uuid), uuid, entityId, name, elytra, underwater, swimming, sneaking, capePart,
                xRot, yRot, bodyYaw, tickCount, x, y, z, tickStamp);
    }

    private static Fact track(
            Fact existing,
            UUID uuid,
            int entityId,
            String name,
            boolean elytra,
            boolean underwater,
            boolean swimming,
            boolean sneaking,
            boolean capePart,
            float xRot,
            float yRot,
            float bodyYaw,
            int tickCount,
            double x,
            double y,
            double z,
            long tickStamp
    ) {
        if (existing == null) {
            Fact created = new Fact(uuid);
            created.update(entityId, name, elytra, underwater, swimming, sneaking, capePart,
                    xRot, yRot, bodyYaw, tickCount, x, y, z, true, tickStamp);
            BY_ID.put(uuid, created);
            ENTITY.put(entityId, uuid);
            return created;
        }
        int oldEntityId = existing.entityId;
        boolean respawned = oldEntityId != entityId;
        existing.update(entityId, name, elytra, underwater, swimming, sneaking, capePart,
                xRot, yRot, bodyYaw, tickCount, x, y, z, respawned, tickStamp);
        if (respawned) {
            ENTITY.remove(oldEntityId, uuid);
            ENTITY.put(entityId, uuid);
        }
        return existing;
    }

    static void sweepDeparted(long tickStamp, Consumer<UUID> onForget) {
        Iterator<Map.Entry<UUID, Fact>> it = BY_ID.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Fact> entry = it.next();
            Fact fact = entry.getValue();
            if (fact.stamp != tickStamp) {
                UUID id = entry.getKey();
                ENTITY.remove(fact.entityId, id);
                it.remove();
                onForget.accept(id);
            }
        }
    }

    static void clearForTest() {
        BY_ID.clear();
        ENTITY.clear();
        previousLevel = null;
    }

    public static Fact byUuid(UUID id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static Fact byEntity(int entityId) {
        UUID id = ENTITY.get(entityId);
        return id == null ? null : BY_ID.get(id);
    }
}
