package dev.theancientsouls.myth.mount;

import dev.theancientsouls.ecology.MythAge;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.myth.mount.FlightMounts.text;

/** Separate identities for egg hatchlings. Wild drakes never acquire a mount's owner or saddle. */
public final class FlightMount extends PathfinderMob {
    private static final EntityDataAccessor<Boolean> BABY=flag(), SADDLED=flag(), AIR=flag(), GUARD=flag();
    private static final EntityDataAccessor<Optional<UUID>> OWNER=SynchedEntityData.defineId(FlightMount.class,
            EntityDataSerializers.OPTIONAL_UUID);
    private static final int GRIFFIN=3, PEGASUS=4;
    private final int kind;
    private final MythAge age=new MythAge();
    private ItemStack saddle=ItemStack.EMPTY;
    private UUID trainer;
    private long expires;
    private int attempts,trial,keys,heldAt,run,attackWait,previousHit,previousThreat;
    private boolean briefing;

    FlightMount(EntityType<? extends FlightMount> type,Level level,int kind) {
        super(type,level);
        this.kind=kind;
        xpReward=kind<3?0:4;
    }

    private static EntityDataAccessor<Boolean> flag() {
        return SynchedEntityData.defineId(FlightMount.class,EntityDataSerializers.BOOLEAN);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(BABY,false);
        data.define(OWNER,Optional.empty());
        data.define(SADDLED,false);
        data.define(AIR,false);
        data.define(GUARD,false);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0,new FloatGoal(this));
        goalSelector.addGoal(3,new WaterAvoidingRandomStrollGoal(this,.8) {
            @Override public boolean canUse() { return ownerId()==null && !isVehicle() && super.canUse(); }
            @Override public boolean canContinueToUse() {
                return ownerId()==null && !isVehicle() && super.canContinueToUse();
            }
        });
        goalSelector.addGoal(4,new LookAtPlayerGoal(this,Player.class,7) {
            @Override public boolean canUse() { return !isVehicle() && super.canUse(); }
            @Override public boolean canContinueToUse() { return !isVehicle() && super.canContinueToUse(); }
        });
    }

    @Override @Nullable public SpawnGroupData finalizeSpawn(ServerLevelAccessor level,DifficultyInstance difficulty,
            MobSpawnType reason,@Nullable SpawnGroupData group) {
        var result=super.finalizeSpawn(level,difficulty,reason,group);
        if (kind>=GRIFFIN && (reason==MobSpawnType.NATURAL || reason==MobSpawnType.CHUNK_GENERATION))
            setBaby(random.nextInt(5)==0);
        return result;
    }

    public String species() { return FlightMounts.SPECIES[kind]; }
    public int element() { return kind<3?kind:-1; }
    @Nullable public UUID ownerId() { return entityData.get(OWNER).orElse(null); }
    public boolean saddled() { return entityData.get(SADDLED); }
    public boolean airborne() { return entityData.get(AIR); }
    public boolean assisting() { return entityData.get(GUARD); }
    @Override public boolean isBaby() { return entityData.get(BABY); }
    @Override public boolean canUseSlot(EquipmentSlot slot) { return false; }
    @Override public boolean canBeLeashed() { return !isVehicle() && ownerId()==null; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean isAlliedTo(Entity entity) {
        return entity.getUUID().equals(ownerId()) || super.isAlliedTo(entity);
    }

    @Override public void setBaby(boolean baby) {
        if (!age.change(this,BABY,baby)) return;
        float fraction=getHealth()/getMaxHealth();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(FlightMounts.health(kind)*(baby?.5:1));
        getAttribute(Attributes.ARMOR).setBaseValue(FlightMounts.armor(kind)*(baby?.5:1));
        setHealth(fraction*getMaxHealth());
        if (baby && !level().isClientSide) {
            ejectPassengers();
            disarm();
        }
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BABY.equals(key)) refreshDimensions();
    }

    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        if (!isBaby()) return getType().getDimensions();
        return kind<3?EntityDimensions.scalable(2.35F,1.95F).withEyeHeight(1.52F)
                :getType().getDimensions().scale(.62F);
    }

    @Override protected Vec3 getPassengerAttachmentPoint(Entity passenger,EntityDimensions dimensions,float partialTick) {
        return new Vec3(0,kind<3?2.75:kind==GRIFFIN?1.32:1.39,0);
    }

    void bind(UUID owner) {
        if (ownerId()!=null) throw new IllegalStateException("Mount already bonded");
        entityData.set(OWNER,Optional.of(owner));
        setPersistenceRequired();
        if (isLeashed()) dropLeash(true,true);
        getNavigation().stop();
        trainer=null;
        expires=0;
        trial=attempts=0;
        disarm();
    }

    public boolean pilot(Player player) {
        return player.level()==level() && level().dimension()!=dev.theancientsouls.abyss.gate.AbyssGates.ABYSS
                && player==getFirstPassenger() && player.isAlive() && !player.isSpectator()
                && player.getUUID().equals(ownerId()) && saddled() && !isBaby() && isAlive();
    }

    boolean mayBoard(Entity passenger) {
        if (!(passenger instanceof Player player) || !player.isAlive() || player.isSpectator()
                || player.level()!=level() || level().dimension()==dev.theancientsouls.abyss.gate.AbyssGates.ABYSS
                || isBaby() || isVehicle() || !isAlive()) return false;
        if (ownerId()!=null) return player.getUUID().equals(ownerId()) && saddled();
        return kind==PEGASUS && supported() && trial>0 && player.getUUID().equals(trainer);
    }

    @Override protected boolean canAddPassenger(Entity passenger) { return mayBoard(passenger); }

    private void disarm() {
        entityData.set(GUARD,false);
        getNavigation().stop();
        setTarget(null);
    }

    @Override protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (level().isClientSide) return;
        keys=run=0;
        disarm();
        setDeltaMovement(Vec3.ZERO);
        if (passenger instanceof Player player && pilot(player)) {
            var hint=text("controls",Component.keybind("key.jump"),Component.keybind("key.sprint"),
                    Component.keybind("key.sneak"));
            if (!briefing) {
                player.displayClientMessage(hint,false);
                player.displayClientMessage(text("hover"),false);
                briefing=true;
            }
            player.displayClientMessage(hint,true);
        }
    }

    @Override protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (level().isClientSide) return;
        keys=run=trial=0;
        setDeltaMovement(Vec3.ZERO);
        if (passenger instanceof Player player && player.getUUID().equals(ownerId()))
            player.displayClientMessage(element()>=0
                    ? text("commands",Component.keybind("key.use"),Component.keybind("key.sneak"))
                    : text("unsaddle",Component.keybind("key.sneak"),Component.keybind("key.use")),true);
    }

    private boolean claim(Player player) {
        if (trainer!=null && !player.getUUID().equals(trainer) && level().getGameTime()<expires) return false;
        if (level().getGameTime()>=expires || !player.getUUID().equals(trainer)) attempts=0;
        trainer=player.getUUID();
        expires=level().getGameTime()+1200;
        return true;
    }

    private InteractionResult note(Player player,String key,Object... args) {
        player.displayClientMessage(text(key,args),true);
        return InteractionResult.CONSUME;
    }

    @Override protected InteractionResult mobInteract(Player player,InteractionHand hand) {
        if (player.isSpectator() || player instanceof FakePlayer || hand!=InteractionHand.MAIN_HAND)
            return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (isVehicle()) return note(player,"occupied");
        var stack=player.getItemInHand(hand);
        if (ownerId()==null) {
            if (kind==GRIFFIN) {
                if (!stack.is(Items.RABBIT)) return note(player,"rabbit");
                if (!claim(player)) return note(player,"training");
                stack.consume(1,player);
                playSound(SoundEvents.FOX_EAT,.8f,1);
                if (++attempts<4) return note(player,"feed",attempts);
                bind(player.getUUID());
                level().broadcastEntityEvent(this,(byte)7);
                return note(player,"bond");
            }
            if (kind!=PEGASUS) return note(player,"egg");
            if (isBaby()) return note(player,"young");
            if (!supported() || !stack.isEmpty() || player.isShiftKeyDown()) return note(player,"trial");
            if (!claim(player)) return note(player,"training");
            trial=40;
            if (!player.startRiding(this)) { trial=0; return InteractionResult.FAIL; }
            return note(player,"trial_start");
        }
        if (!player.getUUID().equals(ownerId())) return note(player,"owner");
        if (isBaby()) return note(player,"young");
        if (stack.is(Items.SADDLE) && !saddled()) {
            saddle=stack.consumeAndReturn(1,player);
            entityData.set(SADDLED,true);
            playSound(SoundEvents.HORSE_SADDLE,.8f,1);
            return note(player,"ready");
        }
        if (element()>=0 && stack.is(Items.STICK)) {
            if (assisting()) {
                disarm();
                return note(player,"stay");
            }
            entityData.set(GUARD,true);
            previousThreat=player.getLastHurtByMobTimestamp();
            previousHit=player.getLastHurtMobTimestamp();
            return note(player,"assist");
        }
        if (!stack.isEmpty()) return note(player,"only_saddle");
        if (!saddled()) return note(player,"saddle");
        if (player.isShiftKeyDown()) {
            var returned=saddle;
            saddle=ItemStack.EMPTY;
            entityData.set(SADDLED,false);
            player.getInventory().placeItemBackInInventory(returned);
            return note(player,"removed");
        }
        return player.startRiding(this)?InteractionResult.CONSUME:InteractionResult.FAIL;
    }

    /** Six digital controls, never a position, velocity, attack target or inventory change. */
    boolean controls(Player player,int input) {
        if (!pilot(player) || input<0 || input>63) return false;
        heldAt=tickCount;
        keys=input;
        return true;
    }

    boolean driving() { return keys!=0 && tickCount-heldAt<=14; }

    private void fly(boolean flying) {
        if (airborne()!=flying) {
            entityData.set(AIR,flying);
            setNoGravity(flying);
            run=0;
        }
    }

    private void guide(Vec3 velocity) {
        var next=getBoundingBox().expandTowards(velocity);
        if (!level().getWorldBorder().isWithinBounds(next)
                || !level().hasChunksAt(BlockPos.containing(next.minX,next.minY,next.minZ),
                BlockPos.containing(next.maxX,next.maxY,next.maxZ))) return;
        if (velocity.lengthSqr()>0) move(MoverType.SELF,velocity);
    }

    // The server simulates movement and collisions. Vanilla's controllingPassenger is intentionally
    // unset so a client-supplied MoveVehicle position cannot override this travel step.
    @Override public void travel(Vec3 input) {
        if (!isVehicle() && !airborne()) {
            super.travel(input);
            return;
        }
        if (level().isClientSide) {
            calculateEntityAnimation(airborne());
            return;
        }
        if (!(getFirstPassenger() instanceof Player player) || !pilot(player)) {
            if (airborne()) {
                guide(new Vec3(0,-.23,0));
                fallDistance=0;
                if (onGround() || isInWater()) fly(false);
            } else super.travel(Vec3.ZERO);
            return;
        }
        int control=driving()?keys:0;
        int forward=(control&1)-((control>>1)&1);
        int left=((control>>2)&1)-((control>>3)&1);
        int vertical=((control>>4)&1)-((control>>5)&1);
        if (vertical>0 || !onGround() && !isInWater() && !airborne() && getDeltaMovement().y<-.15) fly(true);
        if (control!=0) {
            setYRot(player.getYRot());
            yBodyRot=getYRot();
            setYHeadRot(getYRot());
        }
        // A heavy pack slows horizontal travel. Never take away hover or a safe descent.
        var planar=new Vec3(left,0,forward).normalize().scale(dev.theancientsouls.accessories.Accessories.loadFactor(player));
        if (!airborne()) {
            setSpeed(kind==PEGASUS?.32f:.27f);
            super.travel(planar);
            return;
        }
        run=forward>0 && !dev.theancientsouls.trauma.Trauma.sprintDisabled(player)?Math.min(60,run+1):0;
        double speed=(kind==2?.59:kind==PEGASUS?.56:.52)*(1+.20*run/60);
        Vec3 motion=planar.scale(speed).yRot(-getYRot()*Mth.DEG_TO_RAD).add(0,vertical*.34,0);
        setDeltaMovement(Vec3.ZERO);
        fallDistance=0;
        guide(motion);
        if (vertical<0 && (onGround() || isInWater())) fly(false);
        calculateEntityAnimation(true);
    }

    // A zero-motion tick can clear the ground flag before gravity makes the next downward step.
    // Require real supporting terrain, not a client assertion or another entity under the horse.
    private boolean supported() {
        var feet=getBoundingBox().setMaxY(getY()).expandTowards(0,-.055,0);
        return !isInWater() && level().getBlockCollisions(this,feet).iterator().hasNext();
    }

    private void tryRide(Player player) {
        if (trial<=0 || !player.getUUID().equals(trainer) || !supported()) {
            player.stopRiding();
            return;
        }
        if (--trial>0) return;
        if (++attempts>=3) {
            bind(player.getUUID());
            level().broadcastEntityEvent(this,(byte)7);
            player.stopRiding();
            note(player,"bond");
        } else {
            playSound(SoundEvents.HORSE_ANGRY,.6f,1);
            player.stopRiding();
            note(player,"buck",attempts);
        }
    }

    private boolean validEnemy(Player owner,@Nullable LivingEntity foe) {
        return foe instanceof Enemy && foe.isAlive() && foe.level()==level() && !foe.isAlliedTo(owner)
                && !owner.isAlliedTo(foe) && foe.distanceToSqr(owner)<=18*18 && distanceToSqr(foe)<=24*24;
    }

    private void guard(ServerLevel level) {
        var player=level.getPlayerByUUID(ownerId());
        if (player==null || !player.isAlive() || player.isSpectator() || player.distanceToSqr(this)>24*24) {
            disarm();
            return;
        }
        help(player);
    }

    void help(Player player) {
        if (isVehicle() || isBaby() || !assisting() || element()<0 || !player.getUUID().equals(ownerId())) return;
        if (previousHit!=player.getLastHurtMobTimestamp()) {
            previousHit=player.getLastHurtMobTimestamp();
            if (validEnemy(player,player.getLastHurtMob())) setTarget(player.getLastHurtMob());
        }
        if (previousThreat!=player.getLastHurtByMobTimestamp()) {
            previousThreat=player.getLastHurtByMobTimestamp();
            if (validEnemy(player,player.getLastHurtByMob())) setTarget(player.getLastHurtByMob());
        }
        var foe=getTarget();
        if (!validEnemy(player,foe)) {
            setTarget(null);
            getNavigation().stop();
            return;
        }
        if (tickCount%10==0) getNavigation().moveTo(foe,1.15);
        if (attackWait==0 && distanceToSqr(foe)<16 && hasLineOfSight(foe)) {
            attackWait=30;
            swing(InteractionHand.MAIN_HAND);
            if (doHurtTarget(foe)) {
                if (kind==0) foe.igniteForSeconds(2);
                if (kind==1) foe.setTicksFrozen(Math.min(foe.getTicksRequiredToFreeze(),foe.getTicksFrozen()+55));
                if (kind==2) foe.knockback(.65,getX()-foe.getX(),getZ()-foe.getZ());
            }
        }
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level) || !isAlive()) return;
        age.tick(this,()->onGround() && !airborne());
        if (attackWait>0) attackWait--;
        if (getFirstPassenger() instanceof Player rider) {
            if (kind==PEGASUS && ownerId()==null) tryRide(rider);
            else if (!pilot(rider)) rider.stopRiding();
        } else if (assisting() && !airborne() && ownerId()!=null) guard(level);
    }

    /** The two wild species share a registry entry with their owned form. Player gear is separate. */
    public boolean wildHarvest() { return element()<0 && ownerId()==null && !isBaby(); }

    @Override public boolean shouldDropExperience() { return wildHarvest() && super.shouldDropExperience(); }

    @Override protected void dropFromLootTable(DamageSource source,boolean recentlyHit) {
        if (wildHarvest()) super.dropFromLootTable(source,recentlyHit);
    }

    @Override protected void dropCustomDeathLoot(ServerLevel level,DamageSource source,boolean recentlyHit) {
        super.dropCustomDeathLoot(level,source,recentlyHit);
        if (!saddle.isEmpty()) {
            spawnAtLocation(saddle);
            saddle=ItemStack.EMPTY;
            entityData.set(SADDLED,false);
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        age.save(tag);
        if (ownerId()!=null) tag.putUUID("FlightOwner",ownerId());
        if (!saddle.isEmpty()) tag.put("FlightSaddle",saddle.save(registryAccess()));
        if (trainer!=null) {
            tag.putUUID("FlightTrainer",trainer);
            tag.putLong("FlightExpires",expires);
            tag.putInt("FlightBond",attempts);
        }
        tag.putBoolean("FlightAir",airborne());
        tag.putBoolean("FlightBriefing",briefing);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        float health=getHealth();
        age.load(this,tag);
        setHealth(Math.min(health,getMaxHealth()));
        entityData.set(OWNER,tag.hasUUID("FlightOwner")?Optional.of(tag.getUUID("FlightOwner")):Optional.empty());
        if (ownerId()!=null) setPersistenceRequired();
        saddle=ownerId()!=null && tag.contains("FlightSaddle",Tag.TAG_COMPOUND)
                ? ItemStack.parseOptional(registryAccess(),tag.getCompound("FlightSaddle")):ItemStack.EMPTY;
        if (!saddle.is(Items.SADDLE) || saddle.getCount()!=1) saddle=ItemStack.EMPTY;
        entityData.set(SADDLED,!saddle.isEmpty());
        trainer=ownerId()==null && tag.hasUUID("FlightTrainer")?tag.getUUID("FlightTrainer"):null;
        expires=tag.getLong("FlightExpires");
        attempts=Mth.clamp(tag.getInt("FlightBond"),0,kind==PEGASUS?2:3);
        briefing=tag.getBoolean("FlightBriefing");
        keys=trial=run=0;
        disarm();
        boolean flying=tag.getBoolean("FlightAir") && !isBaby() && saddled();
        entityData.set(AIR,flying);
        setNoGravity(flying);
    }
}
