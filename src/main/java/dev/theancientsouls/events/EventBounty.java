package dev.theancientsouls.events;

import java.util.UUID;
import java.util.List;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Per-target damage survives chunk unload. The shared window owns each player's receipt. */
@EventBusSubscriber(modid=MOD_ID)
public final class EventBounty {
    private static final int MAX_CONTRIBUTORS=64;
    private EventBounty() {}

    public enum Status { NONE, HIT, QUALIFIED, QUEUED, PAID, FULL }
    /** Legacy supplies can predate storage of the event kind. Do not guess a provenance. */
    public record Due(@javax.annotation.Nullable EventKind kind,EventRules.Reward reward) {
        public Due {
            if (!reward.allowed(kind)) throw new IllegalArgumentException("Invalid event supply");
        }
    }
    public record Rewards(Status status,boolean loot,@javax.annotation.Nullable Due offer,List<Due> pending) {
        public static final Rewards EMPTY=new Rewards(Status.NONE,false,null,List.of());
        public Rewards {
            pending=List.copyOf(pending);
            if (pending.size()>64) throw new IllegalArgumentException("Oversize pending queue");
        }
    }

    /** Restore only actual saved hits, without loading any mob, chunk or neighboring player. */
    @SubscribeEvent public static void restore(EntityJoinLevelEvent event) {
        if (!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !(event.getEntity() instanceof Mob mob)
                || !(mob instanceof dev.theancientsouls.ecology.RimeLurker
                     || mob.getType()==net.minecraft.world.entity.EntityType.MAGMA_CUBE
                     || mob.getType()==net.minecraft.world.entity.EntityType.ENDERMAN)
                || EventEncounters.id(mob)<=0) return;
        var ledger=WorldEvents.data(level);
        if (ledger.window==null || ledger.window.id()!=EventEncounters.id(mob)
                || ledger.window.kind().dimension()!=level.dimension()) return;
        var damage=mob.getPersistentData().getCompound(EventEncounters.KEY).getCompound("Damage");
        int checked=0;
        for (var key:damage.getAllKeys()) {
            if (++checked>MAX_CONTRIBUTORS) break;
            if (key.length()!=36 || !damage.contains(key,Tag.TAG_FLOAT)
                    || !(damage.getFloat(key)>0) || !Float.isFinite(damage.getFloat(key))) continue;
            try {
                var owner=UUID.fromString(key);
                if (owner.toString().equals(key)) ledger.mark(owner,mob);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    public static Rewards progress(ServerPlayer p) {
        if (!WorldEvents.eligible(p)) return Rewards.EMPTY;
        var level=p.serverLevel();
        var ledger=WorldEvents.data(level);
        var window=WorldEvents.current(level);
        boolean loot=level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        var debts=ledger.outstanding(p);
        if (window==null) return new Rewards(Status.NONE,loot,null,debts);
        var offer=new Due(window.kind(),WorldEvents.rules().rewards().get(window.kind()));
        var owner=p.getUUID();
        Status status=Status.NONE;
        if (received(p,window.id())) status=Status.PAID;
        else if (ledger.queued(owner,window.id())) status=Status.QUEUED;
        else if (ledger.full.contains(owner)) status=Status.FULL;
        else if (ledger.hits.containsKey(owner)) {
            status=Status.HIT;
            for (var mob:ledger.hits.get(owner)) {
                if (!loot || !mob.isAlive() || !mob.isAddedToLevel() || !nearby(mob,p,window)
                        || EventEncounters.live(mob)==null) continue;
                var damage=mob.getPersistentData().getCompound(EventEncounters.KEY).getCompound("Damage");
                float value=damage.getFloat(p.getStringUUID());
                if (value>0 && Float.isFinite(value)) { status=Status.QUALIFIED; break; }
            }
        }
        return new Rewards(status,loot,offer,debts);
    }

    private static boolean nearby(Mob mob, ServerPlayer player, WorldEvents.Window window) {
        return player!=null && player.level()==mob.level() && player.isAlive() && !player.isRemoved()
                && !(player instanceof FakePlayer) && !player.isSpectator() && !player.isCreative()
                && player.connection!=null && !player.hasDisconnected() && !player.isAlliedTo(mob)
                && window.contains(player.blockPosition()) && player.distanceToSqr(mob)<=64*64;
    }

    @SubscribeEvent public static void hurt(LivingDamageEvent.Post event) {
        float amount=event.getNewDamage();
        if (!(amount>0) || !Float.isFinite(amount) || !(event.getEntity() instanceof Mob mob)
                || !(event.getSource().getEntity() instanceof ServerPlayer player)
                || !(mob.level() instanceof ServerLevel level) || !mob.isAddedToLevel()
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        var window=EventEncounters.live(mob);
        if (window==null || !nearby(mob,player,window)
                || level.getServer().getPlayerList().getPlayer(player.getUUID())!=player) return;
        var damage=mob.getPersistentData().getCompound(EventEncounters.KEY).getCompound("Damage");
        String id=player.getStringUUID();
        if (damage.size()>=MAX_CONTRIBUTORS && !damage.contains(id)) return;
        damage.putFloat(id,Math.min(Float.MAX_VALUE,damage.getFloat(id)+amount));
        var ledger=WorldEvents.data(level);
        ledger.mark(player.getUUID(),mob);
        ledger.full.remove(player.getUUID());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void died(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.isAddedToLevel() || mob.isRemoved() || !mob.isDeadOrDying()) return;
        var window=EventEncounters.live(mob);
        if (window==null) return;
        var state=mob.getPersistentData().getCompound(EventEncounters.KEY);
        var damage=state.getCompound("Damage");
        state.remove("Damage");
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        int checked=0;
        for (String id:damage.getAllKeys()) {
            if (++checked>MAX_CONTRIBUTORS) break;
            if (id.length()!=36 || !damage.contains(id,Tag.TAG_FLOAT)
                    || !(damage.getFloat(id)>0) || !Float.isFinite(damage.getFloat(id))) continue;
            UUID owner;
            try { owner=UUID.fromString(id); }
            catch (IllegalArgumentException invalid) { continue; }
            if (!owner.toString().equals(id)) continue;
            var p=level.getServer().getPlayerList().getPlayer(owner);
            if (nearby(mob,p,window)) deliver(p,window);
        }
    }

    // Keep exact ids in payment order. A newer reward can be claimed before an older debt fits.
    private static final String PAID = MOD_ID + "_event_paid";
    private static final int HISTORY = 128;

    static boolean received(ServerPlayer p, long id) {
        var data=p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        long[] ids=data.getLongArray(PAID);
        for (int i=Math.max(0,ids.length-HISTORY); i<ids.length; i++)
            if (ids[i]==id) return true;
        return false;
    }

    private static void deliver(ServerPlayer p, WorldEvents.Window window) {
        var ledger=WorldEvents.data(p.serverLevel());
        var owner=p.getUUID();
        long id=window.id();
        if (ledger.claimed.contains(owner) || received(p,id)) return;
        var reward=WorldEvents.rules().reward(window.kind());
        int destination=destination(p,reward);
        if (destination<0 && !ledger.canQueue(owner,id)) {
            ledger.full.add(owner);
            p.displayClientMessage(Component.translatable("event."+MOD_ID+".pending_full")
                    .withStyle(ChatFormatting.RED),false);
            return;
        }
        if (!WorldEvents.claim(p,id)) return;
        if (destination<0) {
            ledger.defer(owner,id,WorldEvents.rules().rewards().get(window.kind()));
            notify(p,reward,"reward_pending");
        } else {
            deposit(p,reward,destination,id);
            notify(p,reward,"reward");
        }
    }

    /** Old debts belong to the player, independent of dimension, active events and data pack changes. */
    static boolean flush(ServerPlayer p) {
        var level=p.serverLevel();
        if (!level.getServer().isSameThread() || !WorldEvents.eligible(p)
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return false;
        var ledger=WorldEvents.data(level);
        var owner=p.getUUID();
        var due=ledger.firstPending(owner);
        if (due==null) return false;
        long id=due.getKey();
        if (received(p,id)) {
            ledger.paid(owner,id);
            return false;
        }
        var entry=due.getValue();
        var reward=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(entry.item())),entry.count());
        int destination=destination(p,reward);
        if (destination<0) return false;
        deposit(p,reward,destination,id);
        ledger.paid(owner,id);
        notify(p,reward,"reward");
        return true;
    }

    private static int destination(ServerPlayer p, ItemStack reward) {
        if (reward.isEmpty() || reward.getCount()>reward.getMaxStackSize()) return -1;
        var inventory=p.getInventory();
        for (int i=0; i<inventory.items.size(); i++) {
            var stack=inventory.getItem(i);
            if (ItemStack.isSameItemSameComponents(stack,reward)
                    && stack.getCount()<=stack.getMaxStackSize()-reward.getCount()) return i;
        }
        return inventory.getFreeSlot();
    }

    private static void deposit(ServerPlayer p, ItemStack reward, int destination, long id) {
        var inventory=p.getInventory();
        var stack=inventory.getItem(destination);
        if (stack.isEmpty()) inventory.setItem(destination,reward);
        else stack.grow(reward.getCount());
        var root=p.getPersistentData();
        if (!root.contains(Player.PERSISTED_NBT_TAG,Tag.TAG_COMPOUND))
            root.put(Player.PERSISTED_NBT_TAG,new CompoundTag());
        var data=root.getCompound(Player.PERSISTED_NBT_TAG);
        long[] ids=data.getLongArray(PAID);
        int keep=Math.min(ids.length,HISTORY-1);
        long[] next=new long[keep+1];
        System.arraycopy(ids,ids.length-keep,next,0,keep);
        next[keep]=id;
        data.putLongArray(PAID,next);
        inventory.setChanged();
    }

    private static void notify(ServerPlayer p, ItemStack reward, String key) {
        p.displayClientMessage(Component.translatable("event."+MOD_ID+"."+key,
                reward.getHoverName(),reward.getCount()).withStyle(ChatFormatting.GOLD),false);
    }
}
