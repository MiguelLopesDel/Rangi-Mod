package io.github.miguellopesdel.rangi.petrify;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * How much of a creature is stone. Stone grows as spheres ("seeds") from every point the ray
 * touched, in the body's own frame (they turn with it): x to its left, y up from the feet,
 * z where it faces. Geometry only, shared by both sides; the server owns the growth.
 */
public final class Petrification {
    public static final String TAG = "rangi:stone";
    public static final int MAX_SEEDS = 8;

    /** One sphere of stone. */
    public static final class Seed {
        public float x, y, z, r;

        public Seed(float x, float y, float z, float r) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.r = r;
        }

        float distance(double px, double py, double pz) {
            return (float) Math.sqrt((px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z));
        }
    }

    /** Body parts that stop working as soon as the stone reaches their centre. */
    public enum Limb { HEAD, TORSO, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG }

    public final List<Seed> seeds = new ArrayList<>();

    public boolean isEmpty() {
        return seeds.isEmpty();
    }

    // ------------------------------------------------------------------ frames

    /** The yaw the body is drawn with: multipart bodies (dragons) turn by yRot, others by the body. */
    public static float bodyYaw(LivingEntity e) {
        return e.isMultipartEntity() ? e.getYRot() : e.yBodyRot;
    }

    public static float bodyYaw(LivingEntity e, float partialTick) {
        return e.isMultipartEntity() ? Mth.rotLerp(partialTick, e.yRotO, e.getYRot()) : Mth.rotLerp(partialTick, e.yBodyRotO, e.yBodyRot);
    }

    /** World offset from the feet -> body frame. */
    public static Vec3 toLocal(LivingEntity e, Vec3 world) {
        double yaw = Math.toRadians(bodyYaw(e));
        double dx = world.x - e.getX(), dy = world.y - e.getY(), dz = world.z - e.getZ();
        double c = Math.cos(yaw), s = Math.sin(yaw);
        return new Vec3(dx * c + dz * s, dy, -dx * s + dz * c);
    }

    /** Body frame -> offset from the feet in world axes, for a given body yaw. */
    public static Vec3 toWorldOffset(float bodyYaw, double lx, double ly, double lz) {
        double yaw = Math.toRadians(bodyYaw);
        double c = Math.cos(yaw), s = Math.sin(yaw);
        return new Vec3(lx * c - lz * s, ly, lx * s + lz * c);
    }

    /**
     * Centre of a limb in the body frame: a humanoid layout scaled to the hitbox, or for a
     * multipart body (a dragon) its actual head part. Null when the body has no such limb.
     */
    public static Vec3 limbCentre(LivingEntity e, Limb limb) {
        if (e.isMultipartEntity() && e.getParts() != null && e.getParts().length > 0) {
            if (limb != Limb.HEAD) {
                return null;
            }
            net.minecraftforge.entity.PartEntity<?> head = head(e);
            return head == null ? null : toLocal(e, head.getBoundingBox().getCenter());
        }
        double w = e.getBbWidth() / 2.0, h = e.getBbHeight();
        return switch (limb) {
            case HEAD -> new Vec3(0, h * 0.875, 0);
            case TORSO -> new Vec3(0, h * 0.56, 0);
            // the body's right is -x in this frame
            case RIGHT_ARM -> new Vec3(-w * 1.25, h * 0.625, 0);
            case LEFT_ARM -> new Vec3(w * 1.25, h * 0.625, 0);
            case RIGHT_LEG -> new Vec3(-w * 0.42, h * 0.21, 0);
            case LEFT_LEG -> new Vec3(w * 0.42, h * 0.21, 0);
        };
    }

    public boolean covers(double x, double y, double z) {
        for (Seed s : seeds) {
            if (s.distance(x, y, z) <= s.r) {
                return true;
            }
        }
        return false;
    }

    public boolean limb(LivingEntity e, Limb limb) {
        Vec3 c = limbCentre(e, limb);
        return c != null && covers(c.x, c.y, c.z);
    }

    /** A multipart body's head: the part named "head" (vanilla and modded dragons), else the first part. */
    public static net.minecraftforge.entity.PartEntity<?> head(LivingEntity e) {
        net.minecraftforge.entity.PartEntity<?>[] parts = e.getParts();
        if (parts == null || parts.length == 0) {
            return null;
        }
        for (var part : parts) {
            if (partName(part).toLowerCase(java.util.Locale.ROOT).contains("head")) {
                return part;
            }
        }
        return parts[0];
    }

    private static final java.util.Map<Class<?>, java.lang.reflect.Field> NAME_FIELDS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.lang.reflect.Field NO_FIELD;
    static {
        try {
            NO_FIELD = Petrification.class.getDeclaredField("TAG");
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Parts carry their name in a public "name" field by convention (EnderDragonPart and others). */
    private static String partName(Object part) {
        var field = NAME_FIELDS.computeIfAbsent(part.getClass(), c -> {
            try {
                var f = c.getField("name");
                return f.getType() == String.class ? f : NO_FIELD;
            } catch (NoSuchFieldException ex) {
                return NO_FIELD;
            }
        });
        try {
            return field == NO_FIELD ? "" : String.valueOf(field.get(part));
        } catch (IllegalAccessException ex) {
            return "";
        }
    }

    /** Body sample points in the body frame: a grid over the hitbox, or over every part. */
    private static List<Vec3> samples(LivingEntity e) {
        List<Vec3> out = new ArrayList<>();
        var parts = e.isMultipartEntity() ? e.getParts() : null;
        if (parts != null && parts.length > 0) {
            for (var part : parts) {
                var box = part.getBoundingBox().deflate(part.getBbWidth() * 0.15, part.getBbHeight() * 0.15, part.getBbWidth() * 0.15);
                for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) for (int k = 0; k < 2; k++) {
                    out.add(toLocal(e, new Vec3(i == 0 ? box.minX : box.maxX, j == 0 ? box.minY : box.maxY, k == 0 ? box.minZ : box.maxZ)));
                }
                out.add(toLocal(e, box.getCenter()));
            }
            return out;
        }
        double w = e.getBbWidth() / 2.0, h = e.getBbHeight();
        for (int i = 0; i < 3; i++) for (int j = 0; j < 5; j++) for (int k = 0; k < 3; k++) {
            out.add(new Vec3(-w + w * i, h * (j / 4.0), -w + w * k));
        }
        return out;
    }

    /** The whole body's extent (all parts included): its diagonal and largest half-span. */
    private static double diagonal(LivingEntity e) {
        var box = e.getBoundingBox();
        var parts = e.isMultipartEntity() ? e.getParts() : null;
        if (parts != null) {
            for (var part : parts) {
                box = box.minmax(part.getBoundingBox());
            }
        }
        return Math.sqrt(box.getXsize() * box.getXsize() + box.getYsize() * box.getYsize() + box.getZsize() * box.getZsize());
    }

    /** The arm holding the given hand (main hand follows the player's handedness). */
    public boolean arm(LivingEntity e, boolean mainHand) {
        boolean right = (e.getMainArm() == HumanoidArm.RIGHT) == mainHand;
        return limb(e, right ? Limb.RIGHT_ARM : Limb.LEFT_ARM);
    }

    /** Fraction of the body that is stone, over the body's sample points. */
    public float coverage(LivingEntity e) {
        if (seeds.isEmpty()) {
            return 0.0F;
        }
        List<Vec3> points = samples(e);
        int covered = 0;
        for (Vec3 p : points) {
            if (covers(p.x, p.y, p.z)) {
                covered++;
            }
        }
        return points.isEmpty() ? 0.0F : covered / (float) points.size();
    }

    /** Wholly stone: every sample point and every limb the body has. */
    public boolean full(LivingEntity e) {
        if (coverage(e) < 1.0F) {
            return false;
        }
        for (Limb limb : Limb.values()) {
            if (limbCentre(e, limb) != null && !limb(e, limb)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Helpless: wholly stone, or the head is. A creature with a stone head cannot think, see or
     * aim: no AI, no attack, no ability, even if the rest of it is still flesh.
     */
    public boolean helpless(LivingEntity e) {
        return limb(e, Limb.HEAD) || full(e);
    }

    /** Fraction of the legs that is stone (0, 0.5 or 1). */
    public float legs(LivingEntity e) {
        return ((limb(e, Limb.RIGHT_LEG) ? 1 : 0) + (limb(e, Limb.LEFT_LEG) ? 1 : 0)) / 2.0F;
    }

    // ------------------------------------------------------------------ growth

    /**
     * Radius growth per tick. Bigger and tougher bodies take longer: a bare player is stone in
     * ~4 s, one in diamond armour in ~24 s, a dragon-sized boss in a few minutes (from one
     * seed; holding the ray and hitting several points is much faster).
     */
    public static float rate(LivingEntity e) {
        double diagonal = diagonal(e);
        double health = e.getMaxHealth();
        double armor = e.getAttributeValue(Attributes.ARMOR);
        double toughness = e.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        // Health counts logarithmically: a boss is slower, minutes rather than a quarter of an hour.
        double ticks = 20.0 * diagonal * (1 + Math.log1p(health / 20.0) / Math.log(2)) * (1 + armor / 10.0) * (1 + toughness / 8.0);
        return (float) (diagonal / Math.max(20.0, ticks));
    }

    /** The largest radius a seed needs to cover the whole body from anywhere on it. */
    public static float cap(LivingEntity e) {
        return (float) (diagonal(e) * 1.3);
    }

    /** The ray touches a body point: start a new seed there, or feed the one already there. */
    public void touch(LivingEntity e, Vec3 local, float amount) {
        Seed nearest = null;
        float best = Float.MAX_VALUE;
        for (Seed s : seeds) {
            float gap = s.distance(local.x, local.y, local.z) - s.r;
            if (gap < best) {
                best = gap;
                nearest = s;
            }
        }
        if (nearest != null && (best < 0.35F || seeds.size() >= MAX_SEEDS)) {
            nearest.r = Math.min(cap(e), nearest.r + amount);
        } else {
            seeds.add(new Seed((float) local.x, (float) local.y, (float) local.z, 0.22F));
        }
    }

    public void grow(LivingEntity e, float amount) {
        float cap = cap(e);
        for (Seed s : seeds) {
            s.r = Math.min(cap, s.r + amount);
        }
    }

    /** Stone recedes; seeds that shrink away are gone. */
    public void recede(float amount) {
        seeds.removeIf(s -> (s.r -= amount) <= 0.0F);
    }

    // ------------------------------------------------------------------ storage

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Seed s : seeds) {
            CompoundTag t = new CompoundTag();
            t.putFloat("x", s.x);
            t.putFloat("y", s.y);
            t.putFloat("z", s.z);
            t.putFloat("r", s.r);
            list.add(t);
        }
        tag.put("seeds", list);
        return tag;
    }

    public static Petrification load(CompoundTag tag) {
        Petrification p = new Petrification();
        for (Tag v : tag.getList("seeds", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) v;
            float r = t.getFloat("r");
            if (Float.isFinite(r) && r > 0) {
                p.seeds.add(new Seed(t.getFloat("x"), t.getFloat("y"), t.getFloat("z"), r));
            }
            if (p.seeds.size() >= MAX_SEEDS) {
                break;
            }
        }
        return p;
    }

    public float[] pack() {
        float[] out = new float[seeds.size() * 4];
        for (int i = 0; i < seeds.size(); i++) {
            Seed s = seeds.get(i);
            out[i * 4] = s.x;
            out[i * 4 + 1] = s.y;
            out[i * 4 + 2] = s.z;
            out[i * 4 + 3] = s.r;
        }
        return out;
    }

    public static Petrification unpack(float[] data) {
        Petrification p = new Petrification();
        for (int i = 0; i + 3 < data.length && p.seeds.size() < MAX_SEEDS; i += 4) {
            p.seeds.add(new Seed(data[i], data[i + 1], data[i + 2], Mth.clamp(data[i + 3], 0, 64)));
        }
        return p;
    }
}
