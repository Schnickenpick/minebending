package dev.minebending.fire;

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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
 * A fire blast: flies straight (no gravity), leaves a flame trail (spawned client-side), bursts on whatever it
 * hits. Never sets blocks on fire. Fizzles into steam in water.
 */
public class FireballEntity extends Entity implements net.minecraft.world.entity.projectile.ItemSupplier {
    public static final int MAX_TICKS = 30;
    public static final float DIRECT_DAMAGE = 9.0f;
    public static final float SPLASH_DAMAGE = 4.0f;
    public static final double SPLASH_RADIUS = 1.8;

    private static final EntityDataAccessor<Integer> DATA_OWNER_ID = SynchedEntityData.defineId(FireballEntity.class, EntityDataSerializers.INT);
    private static final ItemStack LOOK = new ItemStack(Items.FIRE_CHARGE);

    private @Nullable UUID ownerUuid;
    private InteractionHand hand = InteractionHand.MAIN_HAND;
    private int age;

    public FireballEntity(EntityType<? extends FireballEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    public static FireballEntity shoot(ServerLevel level, Player owner, InteractionHand hand, Vec3 from, Vec3 velocity) {
        FireballEntity e = new FireballEntity(ModEntities.FIREBALL, level);
        e.setPos(from.x, from.y - 0.25, from.z);       // bounding box is centred on the core
        e.setDeltaMovement(velocity);
        e.ownerUuid = owner.getUUID();
        e.hand = hand;
        e.entityData.set(DATA_OWNER_ID, owner.getId());
        return e;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_OWNER_ID, -1);
    }

    public int ownerEntityId() { return entityData.get(DATA_OWNER_ID); }

    public int age() { return age; }

    @Override
    public ItemStack getItem() { return LOOK; }

    private @Nullable Player owner() {
        return ownerUuid == null ? null : level().getPlayerByUUID(ownerUuid);
    }

    @Override
    public void tick() {
        super.tick();
        age++;
        Vec3 motion = getDeltaMovement();
        if (!(level() instanceof ServerLevel level)) {
            setPos(position().add(motion));         // client: keep flying smoothly between updates
            spawnTrail(level(), position().add(0, getBbHeight() / 2, 0), motion, age);
            return;
        }
        if (isInWater()) {
            fizzle(level);
            return;
        }
        Vec3 start = position().add(0, getBbHeight() / 2, 0);
        Vec3 end = start.add(motion);
        Player owner = owner();

        // entities along the path (owner is immune for the first ticks so you can't hit yourself while punching)
        AABB sweep = getBoundingBox().expandTowards(motion).inflate(0.3);
        List<Entity> hits = level.getEntities(this, sweep,
                e -> e instanceof LivingEntity && e.isAlive() && !e.isSpectator() && (e != owner || age > 10));
        if (!hits.isEmpty()) {
            LivingEntity target = (LivingEntity) hits.get(0);
            hurt(level, target, DIRECT_DAMAGE, motion.normalize().scale(0.7), owner);
            if (owner instanceof ServerPlayer sp) ServerVr.haptic(sp, hand, 0.3f);
            burst(level, target.position().add(0, target.getBbHeight() / 2, 0), owner, target);
            return;
        }
        BlockHitResult block = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, this));
        if (block.getType() == HitResult.Type.BLOCK) {
            if (!level.getFluidState(block.getBlockPos()).isEmpty()) {
                setPos(block.getLocation());
                fizzle(level);
            } else {
                burst(level, block.getLocation().add(Vec3.atLowerCornerOf(block.getDirection().getUnitVec3i()).scale(0.3)), owner, null);
            }
            return;
        }
        setPos(position().add(motion));
        if (age > MAX_TICKS) burst(level, position().add(0, getBbHeight() / 2, 0), owner, null);
    }

    /** Burst: splash damage + ignition around {@code at}, big fire flash for everyone nearby. */
    private void burst(ServerLevel level, Vec3 at, @Nullable Player owner, @Nullable LivingEntity alreadyHit) {
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(SPLASH_RADIUS),
                e -> e.isAlive() && !e.isSpectator() && e != alreadyHit && e != owner)) {
            Vec3 away = e.position().subtract(at).multiply(1, 0, 1);
            hurt(level, e, SPLASH_DAMAGE, away.lengthSqr() > 1e-4 ? away.normalize().scale(0.35) : Vec3.ZERO, owner);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.5f, 1.6f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1.0f, 0.8f);
        FxPayload.send(level, FxPayload.Kind.BURST, at, getDeltaMovement().normalize());
        discard();
    }

    private void fizzle(ServerLevel level) {
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8f, 1.2f);
        FxPayload.send(level, FxPayload.Kind.STEAM, position(), Vec3.ZERO);
        discard();
    }

    static void hurt(ServerLevel level, LivingEntity target, float damage, Vec3 knockback, @Nullable Player owner) {
        DamageSource source = owner != null ? level.damageSources().playerAttack(owner) : level.damageSources().inFire();
        if (target.hurtServer(level, source, damage)) {
            target.igniteForSeconds(4);
            if (knockback.lengthSqr() > 0) {
                target.push(knockback.x, 0.2 + knockback.y, knockback.z);
                target.hurtMarked = true;
            }
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }

    @Override
    public boolean isPickable() { return false; }

    @Override
    public boolean isOnFire() { return false; }       // it IS fire; no burning overlay

    @Override
    public boolean shouldBeSaved() { return false; }  // a fireball never survives a reload

    @Override
    protected void addAdditionalSaveData(ValueOutput output) { }

    @Override
    protected void readAdditionalSaveData(ValueInput input) { }

    /** Used by the client to spawn the trail. */
    public static void spawnTrail(Level level, Vec3 core, Vec3 motion, int age) {
        var r = level.getRandom();
        for (int i = 0; i < 4; i++) {
            double f = i / 4.0;
            Vec3 p = core.subtract(motion.scale(f));
            level.addParticle(ParticleTypes.FLAME, p.x + (r.nextDouble() - 0.5) * 0.3, p.y + (r.nextDouble() - 0.5) * 0.3,
                    p.z + (r.nextDouble() - 0.5) * 0.3, motion.x * 0.05, motion.y * 0.05 + 0.01, motion.z * 0.05);
        }
        if ((age & 1) == 0) level.addParticle(ParticleTypes.SMOKE, core.x, core.y, core.z, 0, 0.02, 0);
        if (r.nextInt(3) == 0) level.addParticle(ParticleTypes.LAVA, core.x, core.y, core.z, 0, 0, 0);
    }
}
