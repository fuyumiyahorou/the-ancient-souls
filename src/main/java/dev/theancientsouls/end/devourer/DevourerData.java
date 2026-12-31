package dev.theancientsouls.end.devourer;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.expedition.ThreatLedger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** End-only authority for all live worms, and the one-way transition to a pending reward. */
final class DevourerData extends SavedData {
    private static final Factory<DevourerData> FACTORY=new Factory<>(DevourerData::new,DevourerData::load);
    static final ResourceKey<Enchantment> STAR_REND=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"star_rend"));
    final Map<UUID,AstralBattle> battles=new HashMap<>();
    final Map<UUID,AstralLanding> pending=new HashMap<>();
    private final ArrayDeque<UUID> searches=new ArrayDeque<>();

    static DevourerData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_astral_devourer");
    }

    static String summon(ServerPlayer player,ItemStack stack) {
        var level=player.serverLevel();
        if (level.dimension()!=Level.END || !AstralBattle.outer(player.position())) return "outer";
        if (stack.isEmpty() || !stack.is(AstralDevourer.BAIT.get()) || player.getCooldowns().isOnCooldown(stack.getItem())
                || level.getDifficulty()==Difficulty.PEACEFUL || !level.getServer().isSameThread()) return "invalid";
        var data=get(level);
        for (var battle:data.battles.values())
            if (battle.center.distanceToSqr(player.position())<192*192) return "busy";
        var guard=AstralDevourer.TYPE.get().create(level);
        if (guard==null || !ThreatLedger.validParticipant(player,level,guard)) return "invalid";
        if (!data.start(level,new AstralBattle(player.position()))) return "space";
        player.getCooldowns().addCooldown(stack.getItem(),20);
        stack.shrink(1);
        level.playSound(null,player.blockPosition(),SoundEvents.END_PORTAL_SPAWN,SoundSource.HOSTILE,1,.65f);
        return null;
    }

    boolean start(ServerLevel level,AstralBattle battle) {
        if (level.dimension()!=Level.END || !AstralBattle.outer(battle.center)
                || level.getDifficulty()==Difficulty.PEACEFUL || pending.containsKey(battle.id)
                || battles.putIfAbsent(battle.id,battle)!=null) return false;
        for (int i=0;i<AstralBattle.SIZE;i++) {
            var pos=BlockPos.containing(battle.parts[i].pos);
            if (pos.getY()<level.getMinBuildHeight()+2 || pos.getY()>level.getMaxBuildHeight()-3
                    || !battle.place(level,i)) {
                battle.close();
                battles.remove(battle.id);
                return false;
            }
        }
        setDirty();
        return true;
    }

    AstralBattle owner(AstralDevourer mob) {
        var battle=battles.get(mob.encounter);
        return battle!=null && battle.alive(mob.section) && battle.parts[mob.section].mob==mob?battle:null;
    }

    void sever(ServerLevel level,AstralBattle battle,AstralDevourer mob,boolean loot) {
        if (!mob.isDeadOrDying() || owner(mob)!=battle) return;
        setDirty();
        if (!battle.lastBlow(mob.section)) {
            battle.breakAt(mob.section);
            return;
        }
        // Remove the live owner before invoking any callbacks. A reentrant death cannot settle twice.
        if (!battles.remove(battle.id,battle)) return;
        var player=battle.recipient(level,mob);
        if (battle.eligible(AstralBattle.now(level),player!=null)) {
            dev.theancientsouls.bestiary.BestiaryLedger.victory(mob,level.players().stream()
                    .filter(p->battle.members.contains(p.getUUID()) && battle.inArena(p)).toList());
            var rewards=new ArrayList<>(ThreatLedger.astralVictory(mob,player,loot));
            if (!rewards.isEmpty()) {
                rewards.add(AstralDevourer.CHITIN.toStack(1+level.random.nextInt(2)));
                if (level.random.nextInt(3)==0) level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                        .getHolder(STAR_REND).ifPresent(key->rewards.add(EnchantedBookItem.createForEnchantment(
                                new EnchantmentInstance(key,1))));
                enqueue(new AstralLanding(battle.id,mob.blockPosition(),battle.members,rewards,Rules.server().bossSouls()));
            }
        }
        battle.close();
    }

    boolean enqueue(AstralLanding landing) {
        if (pending.putIfAbsent(landing.id,landing)!=null) return false;
        searches.addLast(landing.id);
        setDirty();
        return true;
    }

    void tick(ServerLevel level) {
        if (!battles.isEmpty()) {
            // Thorns can kill the attacking head synchronously.
            for (var battle:List.copyOf(battles.values())) {
                if (level.getDifficulty()==Difficulty.PEACEFUL || !battle.tick(level)) {
                    battle.close();
                    battles.remove(battle.id);
                }
            }
            setDirty();
        }
        if (searches.isEmpty() || level.players().isEmpty()) return;
        var id=searches.removeFirst();
        var landing=pending.get(id);
        if (landing.search(level,80)) {
            pending.remove(id);
            setDirty();
        } else searches.addLast(id);
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        var active=new ListTag();
        battles.values().forEach(fight->active.add(fight.save()));
        tag.put("Battles",active);
        var rewards=new ListTag();
        pending.values().forEach(drop->rewards.add(drop.save(registries)));
        tag.put("Pending",rewards);
        return tag;
    }

    static DevourerData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new DevourerData();
        var rewards=tag.getList("Pending",Tag.TAG_COMPOUND);
        for (int i=0;i<rewards.size();i++) {
            var drop=AstralLanding.load(rewards.getCompound(i),registries);
            if (drop!=null) data.enqueue(drop);
        }
        var active=tag.getList("Battles",Tag.TAG_COMPOUND);
        for (int i=0;i<active.size();i++) {
            var battle=AstralBattle.load(active.getCompound(i));
            if (battle!=null && !data.pending.containsKey(battle.id)) data.battles.putIfAbsent(battle.id,battle);
        }
        return data;
    }
}
