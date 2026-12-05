package dev.minebending.water;

import dev.minebending.fire.FireballEntity;
import dev.minebending.network.FxPayload;
import dev.minebending.registry.ModEntities;
import dev.minebending.vr.ServerVr;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A ball of bent water. HELD: flies from its source to the owner's hand and floats there. THROWN: flies fast with a
 * little gravity, knocks back and soaks what it hits (puts out fire, hurts water-sensitive mobs badly), douses fire
 * blasts, and splashes apart on blocks. Never places water blocks; never survives a reload.
 */
public class WaterOrbEntity extends Entity {
    public static final byte HELD = 0, THROWN = 1;
    public static final float DAMAGE = 3.0f;
    public static final float SENSITIVE_DAMAGE = 8.0f;     // blazes, endermen, striders...
    public static final double SPLASH_RADIUS = 1.6;

    private static final EntityDataAccessor<Byte> DATA_MODE = SynchedEntityData.defineId(WaterOrbEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_HAND = SynchedEntityData.defineId(WaterOrbEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Integer> DATA_OWNER_ID = SynchedEntityData.defineId(WaterOrbEntity.class, EntityDataSerializers.INT);

    private static final double HOLD_MAX_SPEED = 1.0;     // blocks/tick while flying to the hand
    private static final int MAX_HELD_TICKS = 20 * 60;
    private static final int MAX_FLIGHT_TICKS = 40;
    private static final double MAX_HOLD_DISTANCE = 16;
    private static final double GRAVITY = 0.02;

    private @Nullable UUID ownerUuid;
    private int ticksInMode;

    public WaterOrbEntity(EntityType<? extends WaterOrbEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    /** A new orb rising out of the water at {@code source}, held by {@code owner}'s {@code hand}. */
    public static WaterOrbEntity draw(ServerLevel level, Vec3 source, Player owner, InteractionHand hand) {
        WaterOrbEntity e = new WaterOrbEntity(ModEntities.WATER_ORB, level);
        e.setPos(source.x, source.y - 0.25, source.z);     // bounding box (0.5) centred on the source point
        e.xo = e.getX();
        e.yo = e.getY();
        e.zo = e.getZ();
        e.ownerUuid = owner.getUUID();
        e.entityData.set(DATA_OWNER_ID, owner.getId());
        e.entityData.set(DATA_HAND, (byte) hand.ordinal());
        e.entityData.set(DATA_MODE, HELD);
        return e;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_MODE, HELD);
        builder.define(DATA_HAND, (byte) 0);
        builder.define(DATA_OWNER_ID, -1);
    }

    public boolean isHeld() { return entityData.get(DATA_MODE) == HELD; }

    public InteractionHand hand() { return InteractionHand.values()[entityData.get(DATA_HAND) & 1]; }

    public int ownerEntityId() { return entityData.get(DATA_OWNER_ID); }

    public @Nullable UUID ownerUuid() { return ownerUuid; }

    private @Nullable Player owner() { return ownerUuid == null ? null : level().getPlayerByUUID(ownerUuid); }

    private Vec3 center() { return position().add(0, getBbHeight() / 2, 0); }

    // --------------------------------------------------------------------------------------------- actions
    /** Throw with the given velocity in blocks/tick. */
    public void launch(Vec3 velocity) {
        entityData.set(DATA_MODE, THROWN);
        ticksInMode = 0;
        setDeltaMovement(velocity);
        hurtMarked = true;
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 0.5f, 1.4f + random.nextFloat() * 0.3f);
    }

    /** Let go without throwing: it falls and splashes. */
    public void drop() { launch(getDeltaMovement().scale(0.2)); }

    // ------------------------------------------------------------------------------------------------ tick
    @Override
    public void tick() {
        super.tick();
        ticksInMode++;
        if (!(level() instanceof ServerLevel level)) {
            if (!isHeld()) {                           // client: keep flying smoothly between updates
                setDeltaMovement(getDeltaMovement().add(0, -GRAVITY, 0));
                setPos(position().add(getDeltaMovement()));
            }
            spawnTrail(level(), center(), getDeltaMovement(), tickCount);
            return;
        }
        if (isHeld()) tickHeld(level);
        else tickThrown(level);
    }

    private void tickHeld(ServerLevel level) {
        Player owner = owner();
        if (owner == null || !owner.isAlive() || owner.level() != level || !WaterBending.canBend(owner)
                || ticksInMode > MAX_HELD_TICKS || owner.distanceToSqr(this) > MAX_HOLD_DISTANCE * MAX_HOLD_DISTANCE) {
            drop();
            return;
        }
        Vec3 delta = holdTarget(owner, hand()).subtract(center());
        double dist = delta.length();
        Vec3 step = dist > HOLD_MAX_SPEED ? delta.scale(HOLD_MAX_SPEED / dist) : delta.scale(0.6);
        setDeltaMovement(step);
        setPos(position().add(step));
        hurtMarked = true;
    }

    /** Where a held orb floats: just in front of the VR hand, or front-right/left of the view on desktop. */
    public static Vec3 holdTarget(Player owner, InteractionHand hand) {
        Vec3 vrHand = ServerVr.handPosition(owner, hand);
        if (vrHand != null) return vrHand.add(ServerVr.handDirection(owner, hand).scale(0.35));
        Vec3 look = owner.getLookAngle();
        Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(hand == InteractionHand.MAIN_HAND ? 0.5 : -0.5);
        return owner.getEyePosition().add(look.scale(1.6)).add(side).add(0, -0.35, 0);
    }

    private void tickThrown(ServerLevel level) {
        Vec3 motion = getDeltaMovement().add(0, -GRAVITY, 0);
        setDeltaMovement(motion);
        Vec3 start = center();
        Vec3 end = start.add(motion);
        Player owner = owner();
        AABB sweep = getBoundingBox().expandTowards(motion).inflate(0.3);

        // water beats fire: douse fire blasts on the way (generous box, both are fast)
        List<FireballEntity> fireballs = level.getEntitiesOfClass(FireballEntity.class, sweep.inflate(0.8), Entity::isAlive);
        if (!fireballs.isEmpty()) {
            FireballEntity fb = fireballs.get(0);
            WaterBending.douse(level, fb);
            splash(level, fb.position(), owner);
            return;
        }
        List<Entity> hits = level.getEntities(this, sweep,
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && (e != owner || ticksInMode > 10));
        if (!hits.isEmpty()) {
            LivingEntity target = (LivingEntity) hits.get(0);
            hit(level, target, motion, owner);
            splash(level, target.position().add(0, target.getBbHeight() / 2, 0), owner);
            return;
        }
        BlockHitResult block = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        if (block.getType() == HitResult.Type.BLOCK) {
            splash(level, block.getLocation(), owner);
            return;
        }
        setPos(position().add(motion));
        if (ticksInMode > MAX_FLIGHT_TICKS || getY() < level.getMinY() - 16) splash(level, center(), owner);
    }

    private void hit(ServerLevel level, LivingEntity target, Vec3 motion, @Nullable Player owner) {
        DamageSource source = owner != null ? level.damageSources().thrown(this, owner) : level.damageSources().drown();
        float damage = target.isSensitiveToWater() ? SENSITIVE_DAMAGE : DAMAGE;
        target.clearFire();
        if (target.hurtServer(level, source, damage)) {
            Vec3 kb = motion.lengthSqr() > 1e-6 ? motion.normalize().scale(0.9) : Vec3.ZERO;
            target.push(kb.x, 0.25, kb.z);
            target.hurtMarked = true;
        }
        if (owner instanceof ServerPlayer sp) ServerVr.haptic(sp, hand(), 0.25f);
    }

    /** Burst into spray: puts out fire around, douses nearby fire blasts. */
    private void splash(ServerLevel level, Vec3 at, @Nullable Player owner) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(SPLASH_RADIUS), Entity::isAlive)) {
            e.clearFire();
        }
        for (FireballEntity fb : level.getEntitiesOfClass(FireballEntity.class, new AABB(at, at).inflate(SPLASH_RADIUS), Entity::isAlive)) {
            WaterBending.douse(level, fb);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 0.8f, 1.1f + random.nextFloat() * 0.3f);
        FxPayload.send(level, FxPayload.Kind.WATER_SPLASH, at, getDeltaMovement());
        discard();
    }

    // ---------------------------------------------------------------------------------------------- misc
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }

    @Override
    public boolean isPickable() { return false; }

    @Override
    public boolean shouldBeSaved() { return false; }  // orbs never survive a reload

    @Override
    protected void addAdditionalSaveData(ValueOutput output) { }

    @Override
    protected void readAdditionalSaveData(ValueInput input) { }

    /** Client: droplets dripping off the orb, spray behind a thrown one. */
    public static void spawnTrail(Level level, Vec3 core, Vec3 motion, int age) {
        var r = level.getRandom();
        if (motion.lengthSqr() > 0.09) {
            for (int i = 0; i < 3; i++) {
                Vec3 p = core.subtract(motion.scale(i / 3.0));
                level.addParticle(ParticleTypes.SPLASH, p.x + (r.nextDouble() - 0.5) * 0.3, p.y + (r.nextDouble() - 0.5) * 0.3,
                        p.z + (r.nextDouble() - 0.5) * 0.3, 0, 0.05, 0);
            }
            if ((age & 1) == 0) level.addParticle(ParticleTypes.DOLPHIN, core.x, core.y, core.z, 0, 0, 0);
        } else if ((age & 1) == 0) {
            level.addParticle(ParticleTypes.DOLPHIN, core.x + (r.nextDouble() - 0.5) * 0.4, core.y + (r.nextDouble() - 0.5) * 0.4,
                    core.z + (r.nextDouble() - 0.5) * 0.4, 0, 0, 0);
        }
        if (r.nextInt(4) == 0) {
            level.addParticle(ParticleTypes.DRIPPING_WATER, core.x + (r.nextDouble() - 0.5) * 0.3, core.y - 0.2,
                    core.z + (r.nextDouble() - 0.5) * 0.3, 0, 0, 0);
        }
    }
}
