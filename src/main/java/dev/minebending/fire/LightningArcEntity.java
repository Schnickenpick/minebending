package dev.minebending.fire;

import dev.minebending.registry.ModEntities;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Purely visual: a jagged, glowing lightning arc from this entity's position to {@code position + target}. Lives a
 * few ticks; the client draws it with the same additive "lightning" render type as vanilla bolts and re-jitters it
 * every couple of ticks so it flickers. All damage is dealt by {@link FireBending} at strike time.
 */
public class LightningArcEntity extends Entity {
    public static final int LIFETIME = 7;

    private static final EntityDataAccessor<Vector3fc> DATA_TARGET = SynchedEntityData.defineId(LightningArcEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Integer> DATA_SEED = SynchedEntityData.defineId(LightningArcEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_WIDTH = SynchedEntityData.defineId(LightningArcEntity.class, EntityDataSerializers.FLOAT);

    private int age;

    public LightningArcEntity(EntityType<? extends LightningArcEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    public static LightningArcEntity create(ServerLevel level, Vec3 from, Vec3 to, float width) {
        LightningArcEntity e = new LightningArcEntity(ModEntities.LIGHTNING_ARC, level);
        e.setPos(from);
        Vec3 d = to.subtract(from);
        e.entityData.set(DATA_TARGET, new Vector3f((float) d.x, (float) d.y, (float) d.z));
        e.entityData.set(DATA_SEED, level.getRandom().nextInt());
        e.entityData.set(DATA_WIDTH, width);
        return e;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_TARGET, new Vector3f(0, 1, 0));
        builder.define(DATA_SEED, 0);
        builder.define(DATA_WIDTH, 1f);
    }

    public Vector3fc target() { return entityData.get(DATA_TARGET); }

    public int seed() { return entityData.get(DATA_SEED); }

    public float width() { return entityData.get(DATA_WIDTH); }

    public int age() { return age; }

    @Override
    public void tick() {
        super.tick();
        if (++age > LIFETIME && !level().isClientSide()) discard();
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) { return distance < 160 * 160; }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }

    @Override
    public boolean isPickable() { return false; }

    @Override
    public boolean shouldBeSaved() { return false; }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) { }

    @Override
    protected void readAdditionalSaveData(ValueInput input) { }
}
