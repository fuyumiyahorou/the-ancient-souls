package dev.theancientsouls.delve;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.adventure.Challenge;
import dev.theancientsouls.delve.DelveProgress.Room;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.realms.RealmGear;
import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.realms.RealmStructure;
import dev.theancientsouls.realms.RealmWings;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class DelveBattle {
    static final String GUARD = MOD_ID + ":delve_guard";
    private static final String IDLE = MOD_ID + ":delve_idle";
    private static final String ENCOUNTER = MOD_ID + ":wing_encounter";
    private static final int RETREAT = 100;
    private DelveBattle() {}

    private static Component text(String key,Object... args) {
        return Component.translatable("delve_battle." + MOD_ID + "." + key,args);
    }

    private static Component roomText(Room room,String key) {
        return room.realm() == null ? text(key,room.rank(), Component.keybind("key.use"))
                : Component.translatable("realm_battle." + MOD_ID + "." + key, Component.keybind("key.use"));
    }

    private static boolean within(Entity entity,BlockPos center,int radius) {
        return entity.getX() >= center.getX()-radius && entity.getX() < center.getX()+radius+1
                && entity.getZ() >= center.getZ()-radius && entity.getZ() < center.getZ()+radius+1
                && entity.getY() >= center.getY() && entity.getY() < center.getY()+5;
    }

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isCreative()
                && !(player instanceof FakePlayer);
    }

    public static boolean inside(ServerPlayer player,BlockPos center) {
        return eligible(player) && within(player,center,4);
    }

    public static boolean inArena(ServerPlayer player,BlockPos center) {
        return eligible(player) && within(player,center,6);
    }

    /** Mirror the activation volume, including its Y limits. No hints on shafts or in corridors. */
    public static Challenge local(ServerPlayer player) {
        if (!eligible(player)) return Challenge.NONE;
        var level=player.serverLevel();
        var at=player.blockPosition();
        var site=DelveStructure.find(level,at);
        if (site!=null) {
            int rank=1+Math.floorDiv(site.center().getY()+4-at.getY(),8);
            if (rank>=1 && rank<=site.stage()) for (int wing=0;wing<=3;wing++) {
                var room=new Room(site,rank,wing);
                if (within(player,room.center(),room.arena()?6:4)) return projection(level,room,2);
            }
        }
        var realm=RealmStructure.find(level,at);
        if (realm!=null) for (int wing=0;wing<=3;wing++) {
            var room=new Room(realm,wing);
            if (within(player,room.center(),room.arena()?6:4)) return projection(level,room,2+realm.kind());
        }
        return Challenge.NONE;
    }

    private static Challenge projection(ServerLevel level,Room room,int kind) {
        var progress=DelveProgress.get(level);
        int mask=progress.replay(room)?progress.mask(room)&7:progress.mask(room);
        return new Challenge(kind,room.rank(),room.wing(),mask,
                progress.remaining(room,level),training(level,room));
    }

    private static Room node(ServerLevel level,BlockPos pos) {
        var site = DelveStructure.find(level,pos);
        if (site != null) for (int rank=1;rank<=site.stage();rank++)
            for (int wing=0;wing<=3;wing++)
                if (site.node(rank,wing).equals(pos)) return new Room(site,rank,wing);
        var realm = RealmStructure.find(level,pos);
        if (realm != null && realm.dimension() == level.dimension()) for (int wing=0;wing<=3;wing++)
            if (realm.node(wing).equals(pos)) return new Room(realm,wing);
        return null;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void explainRemoval(BlockEvent.BreakEvent event) {
        if (event.getState().is(Blocks.LODESTONE) && event.getLevel() instanceof ServerLevel level) {
            var room = node(level,event.getPos());
            if (room == null) return;
            event.getPlayer().displayClientMessage(roomText(room,"protected"),true);
        }
    }

    @SubscribeEvent
    public static void click(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)
                || !player.canInteractWithBlock(event.getPos(),0) || !event.getLevel().hasChunkAt(event.getPos())
                || !event.getLevel().getBlockState(event.getPos()).is(Blocks.LODESTONE)) return;
        var room = node(player.serverLevel(),event.getPos());
        if (room == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        activate(player,room);
    }

    public static boolean activate(ServerPlayer player,BlockPos pos) {
        var room = node(player.serverLevel(),pos);
        return room != null && activate(player,room);
    }

    private static boolean activate(ServerPlayer player,Room room) {
        var level = player.serverLevel();
        var center = room.center();
        if (!eligible(player) || !within(player,center,room.arena() ? 6 : 4)
                || !player.canInteractWithBlock(center.below(),0)
                || !level.getBlockState(center.below()).is(Blocks.LODESTONE)
                || level.getServer().getPlayerList().getPlayer(player.getUUID()) != player) return false;
        var progress = DelveProgress.get(level);
        if (level.getDifficulty() == Difficulty.PEACEFUL) player.displayClientMessage(roomText(room,"peaceful"),true);
        else if (room.wing()>=2 && training(level,room)) player.displayClientMessage(text("dormant"),true);
        else if (progress.active(room)) player.displayClientMessage(text("active"),true);
        else if (!progress.unlocked(room) && !room.arena()) player.displayClientMessage(text("cleared"),true);
        else if (!progress.unlocked(room) && !player.isShiftKeyDown()) player.displayClientMessage(text("rematch"),true);
        else if (room.arena() && progress.remainingCooldown(room,level.getGameTime())>0)
            player.displayClientMessage(text("cooldown",(progress.remainingCooldown(room,level.getGameTime())+19)/20),true);
        else if (!spawn(level,room,player,progress)) player.displayClientMessage(text("blocked"),true);
        else {
            player.displayClientMessage(progress.replay(room)?text("awakened",DelveBoss.type(progress.bossRank(room)).getDescription())
                    :roomText(room,room.arena() ? "boss" : "started"),true);
            return true;
        }
        return false;
    }

    // Only newly surveyed first-age sites start as training grounds. The same markers wake
    // in place, including attachments loaded after the world passes the first milestone.
    private static boolean training(ServerLevel level,Room room) {
        if (room.realm()!=null || room.rank()!=1 || WorldPressure.stage(level)!=0) return false;
        var pos=room.center();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && DelvePiece.beginner(chunk.getExistingDataOrNull(DelveStructure.SITE.get()));
    }

    static int encounter(ServerLevel level,Room room) {
        if (room.realm()!=null) return RealmStructure.encounter(level,room.realm(),room.wing());
        // The pair guarding the third wing always stays together. Only single-guard
        // rooms can trade places, and neither the material payout nor the claim bit moves.
        if (room.wing()>=2) return room.wing();
        var pos=room.center();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        var tag=chunk==null?null:chunk.getExistingDataOrNull(DelveStructure.SITE.get());
        return tag!=null && DelvePiece.initialStage(tag)>0 && (DelveMaze.salt(tag.getLong("LayoutSeed"),room.rank())&4)!=0
                ? 1-room.wing() : room.wing();
    }

    private static boolean spawn(ServerLevel level,Room room,ServerPlayer player,DelveProgress progress) {
        var center = room.center();
        int encounter=encounter(level,room);
        List<Mob> pack;
        if (room.arena()) {
            boolean replay=!progress.unlocked(room);
            int stage=WorldPressure.stage(level);
            int rank=replay && room.realm()==null && player.getMainHandItem().isEmpty()
                    ? Math.max(room.rank(),Math.min(3,stage)) : room.bossRank();
            var boss = DelveBoss.create(level,rank);
            if (boss == null) return false;
            if (replay) {
                var health=boss.getAttribute(Attributes.MAX_HEALTH);
                health.setBaseValue(health.getBaseValue()*(1.1+.05*stage));
                boss.setHealth(boss.getMaxHealth());
                var damage=boss.getAttribute(Attributes.ATTACK_DAMAGE);
                damage.setBaseValue(damage.getBaseValue()+1+stage/3);
            }
            boss.setHome(center);
            pack = List.of(boss);
            if (replay && !progress.rematch(room,boss,level.getGameTime())) return false;
        } else if (room.realm() != null) pack = RealmWings.create(level,room.realm(),encounter);
        else pack = DelveWings.create(level,room.rank(),encounter,training(level,room));
        if (!progress.replay(room) && !progress.start(room,pack)) return false;
        for (var mob : pack) {
            mob.addTag(GUARD);
            if (!room.arena()) mob.getPersistentData().putInt(ENCOUNTER,encounter);
            mob.getPersistentData().putBoolean(MOD_ID + ":elite_checked",true);
            mob.setPersistenceRequired();
            mob.setCanPickUpLoot(false);
            if (!position(level,mob,center,player,room.arena() ? 4 : 3) || !level.addFreshEntity(mob)) {
                progress.release(room);
                for (var placed : pack) if (placed.isAddedToLevel()) placed.discard();
                return false;
            }
            mob.setTarget(player);
        }
        return true;
    }

    private static boolean position(ServerLevel level,Mob mob,BlockPos center,ServerPlayer player,int radius) {
        for (var direction : Direction.Plane.HORIZONTAL) {
            var pos = center.relative(direction,radius);
            if (!level.hasChunkAt(pos.offset(-2,0,-2)) || !level.hasChunkAt(pos.offset(2,0,2))
                    || !level.hasChunkAt(pos.offset(-2,0,2)) || !level.hasChunkAt(pos.offset(2,0,-2))) continue;
            mob.moveTo(Vec3.atBottomCenterOf(pos));
            if (mob.distanceToSqr(player) >= 4 && level.getBlockState(pos.below()).isSolid()
                    && level.noCollision(mob) && !level.containsAnyLiquid(mob.getBoundingBox())
                    && level.getEntitiesOfClass(LivingEntity.class,mob.getBoundingBox(),LivingEntity::isAlive).isEmpty())
                return true;
        }
        return false;
    }

    private static boolean guard(Entity entity) {
        return entity instanceof Mob && entity.getTags().contains(GUARD);
    }

    private static Room current(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || !guard(mob) || mob.isRemoved()
                || level.getEntity(mob.getUUID()) != mob) return null;
        var room = DelveProgress.get(level).owner(mob);
        if (room == null || !within(mob,room.center(),room.arena() ? 6 : 4)) return null;
        if (mob instanceof DelveBoss boss)
            return room.arena() && boss.rank() == DelveProgress.get(level).bossRank(room)
                    && boss.home().equals(room.center()) ? room : null;
        return room.arena() ? null : room;
    }

    public static boolean isLord(LivingEntity entity) {
        return entity instanceof DelveBoss boss && current(boss) != null;
    }

    private static boolean participant(Mob mob,Entity other) {
        if (!(other instanceof ServerPlayer player) || player.level() != mob.level() || !eligible(player)) return false;
        var room = current(mob);
        return room != null && within(player,room.center(),room.arena() ? 6 : 4)
                && player.serverLevel().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void restrict(LivingIncomingDamageEvent event) {
        var attacker = event.getSource().getEntity();
        var target = event.getEntity();
        if (guard(target) && !participant((Mob)target,attacker)
                || guard(attacker) && !participant((Mob)attacker,target)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void death(LivingDeathEvent event) {
        if (guard(event.getEntity()) && !participant((Mob)event.getEntity(),event.getSource().getEntity())) {
            event.setCanceled(true);
            event.getEntity().discard();
        }
    }

    @SubscribeEvent
    public static void portal(EntityTravelToDimensionEvent event) {
        if (guard(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && guard(event.getEntity())) {
            var progress = DelveProgress.get(level);
            var room = progress.owner((Mob)event.getEntity());
            if (room != null) progress.release(room);
        }
    }

    @SubscribeEvent
    public static void fight(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || !guard(mob)
                || !(mob.level() instanceof ServerLevel level) || !mob.isAlive()) return;
        var room = current(mob);
        if (room == null || level.getDifficulty() == Difficulty.PEACEFUL) {
            mob.discard();
            event.setCanceled(true);
            return;
        }
        var center = room.center();
        ServerPlayer nearest = null;
        for (var player : level.players()) {
            if (eligible(player) && within(player,center,room.arena() ? 6 : 4)
                    && (nearest == null || mob.distanceToSqr(player) < mob.distanceToSqr(nearest))) nearest = player;
        }
        var data = mob.getPersistentData();
        if (nearest == null) {
            int idle = data.getInt(IDLE)+1;
            if (idle == 1) {
                mob.setTarget(null);
                mob.getNavigation().stop();
                mob.setNoAi(true);
                if (mob instanceof DelveBoss boss) boss.interrupt();
                else if (room.realm() != null) RealmWings.reset(mob);
                else DelveWings.reset(mob);
            }
            data.putInt(IDLE,idle);
            if (mob instanceof DelveBoss ? BossRecovery.rest(mob) : idle >= RETREAT) {
                mob.discard();
                event.setCanceled(true);
            }
            return;
        }
        if (data.contains(IDLE)) {
            if (mob instanceof DelveBoss) BossRecovery.interrupt(mob);
            mob.setNoAi(false);
            data.remove(IDLE);
        }
        if (mob.getTarget() != nearest) mob.setTarget(nearest);
        if (room.arena()) return;
        int encounter=mob.getPersistentData().getInt(ENCOUNTER);
        if (room.realm() != null) RealmWings.tick(level,mob,center,room.realm(),encounter,nearest);
        else DelveWings.tick(level,mob,center,room.rank(),encounter,nearest);
    }

    // LivingDropsEvent follows an uncancelled death, including when doMobLoot is disabled.
    // Keep the ownership intact throughout LivingDeathEvent for Souls and ThreatLedger.
    @SubscribeEvent(priority = EventPriority.LOWEST,receiveCanceled = true)
    public static void settle(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !guard(mob) || !mob.isDeadOrDying()
                || !(mob.level() instanceof ServerLevel level) || !participant(mob,event.getSource().getEntity())) return;
        var progress = DelveProgress.get(level);
        var room = progress.owner(mob);
        boolean replay=progress.replay(room);
        int share=replay?1:progress.materialCount(room);
        int rank=replay?progress.bossRank(room):room.rank();
        if (!progress.defeat(room,mob)) return;
        if (!event.isCanceled() && level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) {
            if (room.wing()<2) reward(event,level,mob,new ItemStack(room.wing()==0
                    ? net.minecraft.world.item.Items.IRON_INGOT : net.minecraft.world.item.Items.GOLD_INGOT));
            else if (room.realm()==null) reward(event,level,mob,DelveGear.material(rank,share));
            else {
                int kind = room.realm().kind();
                reward(event,level,mob,RealmGear.material(kind,share));
                if (room.arena() && !replay) reward(event,level,mob,RealmRunes.book(level,kind));
            }
        }
        int mask = progress.mask(room);
        var message = room.arena() ? roomText(room,"won")
                : (mask & 7) == 7 ? roomText(room,"opened") : text("progress",Integer.bitCount(mask & 7));
        for (var player : level.players())
            if (eligible(player) && within(player,room.floor(),32)) player.displayClientMessage(message,true);
    }

    private static void reward(LivingDropsEvent event,ServerLevel level,Mob mob,ItemStack stack) {
        var drop = new ItemEntity(level,mob.getX(),mob.getY()+.25,mob.getZ(),stack);
        drop.setDefaultPickUpDelay();
        event.getDrops().add(drop);
    }
}
