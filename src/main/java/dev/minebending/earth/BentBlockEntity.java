package dev.minebending.earth;

import dev.minebending.registry.ModEntities;
import dev.minebending.vr.ServerVr;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A block ripped out of the ground by an earthbender. HELD: flies to and follows the owner's hand. THROWN: ballistic,
 * damages what it hits, then lands as a block again (or drops as an item if there's no room).
 */
public class BentBlockEntity extends Entity {
    public static final byte HELD = 0, THROWN = 1;

    private static final EntityDataAccessor<BlockState> DATA_BLOCK = SynchedEntityData.defineId(BentBlockEntity.class, EntityDataSerializers.BLOCK_STATE);
    private static final EntityDataAccessor<Byte> DATA_MODE = SynchedEntityData.defineId(BentBlockEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> DATA_HAND = SynchedEntityData.defineId(BentBlockEntity.class, EntityDataSerializers.BYTE);
    /** owner's entity id, so clients can tell whose block (and which hand) it is */
    private static final EntityDataAccessor<Integer> DATA_OWNER_ID = SynchedEntityData.defineId(BentBlockEntity.class, EntityDataSerializers.INT);

    /** Max blocks/tick while flying to the hand. */
    private static final double HOLD_MAX_SPEED = 0.9;
    /** Held blocks give up after this long without a hand (owner gone, too far...). */
    private static final int MAX_HELD_TICKS = 20 * 120;
    private static final int MAX_FLIGHT_TICKS = 20 * 20;
    private static final double MAX_HOLD_DISTANCE = 16;

    private @Nullable UUID ownerUuid;
    private int ticksInMode;

    public BentBlockEntity(EntityType<? extends BentBlockEntity> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
    }

    public static BentBlockEntity lift(ServerLevel level, BlockPos pos, BlockState state, Player owner, InteractionHand hand) {
        BentBlockEntity e = new BentBlockEntity(ModEntities.BENT_BLOCK, level);
        e.setBlockState(state);
        e.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        e.xo = e.getX();
        e.yo = e.getY();
        e.zo = e.getZ();
        e.ownerUuid = owner.getUUID();
        e.entityData.set(DATA_OWNER_ID, owner.getId());
        e.entityData.set(DATA_HAND, (byte) hand.ordinal());
        e.entityData.set(DATA_MODE, HELD);
        e.noPhysics = true;
        e.setNoGravity(true);
        return e;
    }

    // ------------------------------------------------------------------------------------------------ data
    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_BLOCK, Blocks.DIRT.defaultBlockState());
        builder.define(DATA_MODE, HELD);
        builder.define(DATA_HAND, (byte) 0);
        builder.define(DATA_OWNER_ID, -1);
    }

    public BlockState getBlockState() { return entityData.get(DATA_BLOCK); }

    public void setBlockState(BlockState state) { entityData.set(DATA_BLOCK, state); }

    public byte mode() { return entityData.get(DATA_MODE); }

    public boolean isHeld() { return mode() == HELD; }

    public InteractionHand hand() { return InteractionHand.values()[entityData.get(DATA_HAND) & 1]; }

    public int ownerEntityId() { return entityData.get(DATA_OWNER_ID); }

    public @Nullable UUID ownerUuid() { return ownerUuid; }

    private @Nullable Player owner() {
        return ownerUuid == null ? null : level().getPlayerByUUID(ownerUuid);
    }

    // --------------------------------------------------------------------------------------------- actions
    /** Launch with the given velocity in blocks/tick. */
    public void launch(Vec3 velocity) {
        entityData.set(DATA_MODE, THROWN);
        ticksInMode = 0;
        noPhysics = false;
        setNoGravity(false);
        setDeltaMovement(velocity);
        hurtMarked = true;
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.GRAVEL_BREAK, SoundSource.PLAYERS, 0.8f, 0.6f);
    }

    /** Let go without throwing: falls straight down and lands. */
    public void drop() { launch(getDeltaMovement().scale(0.3)); }

    // ------------------------------------------------------------------------------------------------ tick
    @Override
    public void tick() {
        super.tick();
        ticksInMode++;
        if (level() instanceof ServerLevel server) {
            if (isHeld()) tickHeld(server);
            else tickThrown(server);
        } else {
            // client: just integrate motion between server updates for smoothness
            if (!isHeld()) {
                applyGravity();
                move(MoverType.SELF, getDeltaMovement());
            }
        }
    }

    private void tickHeld(ServerLevel level) {
        Player owner = owner();
        if (owner == null || !owner.isAlive() || owner.level() != level || ticksInMode > MAX_HELD_TICKS
                || owner.distanceToSqr(this) > MAX_HOLD_DISTANCE * MAX_HOLD_DISTANCE) {
            drop();
            return;
        }
        Vec3 target = holdTarget(owner, hand());
        Vec3 delta = target.subtract(position().add(0, 0.5, 0));
        double dist = delta.length();
        Vec3 step = dist > HOLD_MAX_SPEED ? delta.scale(HOLD_MAX_SPEED / dist) : delta.scale(0.6);
        setDeltaMovement(step);
        setPos(position().add(step));
        hurtMarked = true;
    }

    /** Where a held block floats: in front of the VR hand, or in front of the player's view on desktop. */
    public static Vec3 holdTarget(Player owner, InteractionHand hand) {
        Vec3 vrHand = ServerVr.handPosition(owner, hand);
        if (vrHand != null) {
            Vec3 dir = ServerVr.handDirection(owner, hand);
            return vrHand.add(dir.scale(0.6)).add(0, 0.15, 0);
        }
        Vec3 look = owner.getLookAngle();
        Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(hand == InteractionHand.MAIN_HAND ? 0.6 : -0.6);
        return owner.getEyePosition().add(look.scale(2.2)).add(side).add(0, -0.3, 0);
    }

    private void tickThrown(ServerLevel level) {
        Vec3 start = position();
        applyGravity();
        Vec3 motion = getDeltaMovement().scale(0.99);
        setDeltaMovement(motion);

        // entity hits along this tick's path
        AABB sweep = getBoundingBox().expandTowards(motion).inflate(0.3);
        Player owner = owner();
        List<Entity> hits = level.getEntities(this, sweep, e -> e instanceof LivingEntity && e.isAlive() && e != owner && !e.isSpectator());
        if (!hits.isEmpty()) {
            hitEntity(level, (LivingEntity) hits.get(0), motion, owner);
            return;
        }

        move(MoverType.SELF, motion);
        if (horizontalCollision || verticalCollision || onGround()) {
            land(level, start);
            return;
        }
        if (ticksInMode > MAX_FLIGHT_TICKS || getY() < level.getMinY() - 16) {
            discard();
        }
    }

    private void hitEntity(ServerLevel level, LivingEntity target, Vec3 motion, @Nullable Player owner) {
        double speed = motion.length();                         // blocks/tick
        float damage = (float) Mth.clamp(speed * 5.0, 2.0, 14.0);
        DamageSource source = owner != null ? level.damageSources().thrown(this, owner) : level.damageSources().fallingBlock(this);
        if (target.hurtServer(level, source, damage)) {
            Vec3 kb = motion.normalize().scale(0.4 + speed * 0.3).add(0, 0.25, 0);
            target.push(kb);
            target.hurtMarked = true;
        }
        if (owner instanceof ServerPlayer sp) ServerVr.haptic(sp, hand(), 0.6f);
        shatter(level);
    }

    /** Land as a block where it stopped (or the spot it came from), else drop as an item. */
    private void land(ServerLevel level, Vec3 previous) {
        BlockState state = getBlockState();
        for (BlockPos pos : new BlockPos[] {blockPosition(), BlockPos.containing(previous), blockPosition().above()}) {
            BlockState here = level.getBlockState(pos);
            boolean replaceable = here.isAir() || here.canBeReplaced(new DirectionalPlaceContext(level, pos, Direction.DOWN, ItemStack.EMPTY, Direction.UP));
            if (replaceable && state.canSurvive(level, pos) && level.getEntities(this, new AABB(pos), e -> e instanceof LivingEntity).isEmpty()) {
                level.setBlock(pos, state, Block.UPDATE_ALL);
                level.playSound(null, pos, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1.0f, 0.7f);
                discard();
                return;
            }
        }
        shatter(level);
    }

    /** Break apart: particles + sound, drop the block's item so nothing is lost. */
    private void shatter(ServerLevel level) {
        BlockState state = getBlockState();
        level.levelEvent(2001, blockPosition(), Block.getId(state));     // block break particles + sound
        spawnAtLocation(level, state.getBlock());
        discard();
    }

    // ---------------------------------------------------------------------------------------------- misc
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) { return false; }

    @Override
    public boolean isPickable() { return false; }

    @Override
    protected double getDefaultGravity() { return 0.05; }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        output.store("BlockState", BlockState.CODEC, getBlockState());
        output.putByte("Mode", mode());
        output.putByte("Hand", entityData.get(DATA_HAND));
        if (ownerUuid != null) output.putString("Owner", ownerUuid.toString());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        setBlockState(input.read("BlockState", BlockState.CODEC).orElse(Blocks.DIRT.defaultBlockState()));
        // after a reload nobody is holding it anymore: always continue as a falling block
        entityData.set(DATA_MODE, THROWN);
        entityData.set(DATA_HAND, input.getByteOr("Hand", (byte) 0));
        input.getString("Owner").ifPresent(s -> {
            try { ownerUuid = UUID.fromString(s); } catch (IllegalArgumentException ignored) { }
        });
        noPhysics = false;
        setNoGravity(false);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity serverEntity) {
        return new ClientboundAddEntityPacket(this, serverEntity, Block.getId(getBlockState()));
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        setBlockState(Block.stateById(packet.getData()));
    }
}
