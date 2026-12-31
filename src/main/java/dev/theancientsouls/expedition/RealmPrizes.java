package dev.theancientsouls.expedition;

import dev.theancientsouls.core.PlayerState;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Personal hunt credit only. The room's material/book remain shared drops.
 * Unavailable contributors retain the original kill time, stage and first-clear bonus.
 * The player's permanent first-clear flags and echo timestamps make replay idempotent. */
final class RealmPrizes extends SavedData {
    private static final String KEY=MOD_ID+"_realm_prizes";
    private static final String EMERALDS=MOD_ID+":realm_emeralds", ECHO=MOD_ID+":realm_echo";
    private static final Factory<RealmPrizes> FACTORY=new Factory<>(RealmPrizes::new,RealmPrizes::load);
    private final Map<UUID,ListTag> waiting=new HashMap<>();

    static RealmPrizes get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    void award(ServerLevel level,CompoundTag team,int tier,boolean first,int stage) {
        var server=level.getServer();
        var receipt=new CompoundTag();
        receipt.putInt("Tier",tier);
        receipt.putBoolean("First",first);
        receipt.putInt("Stage",stage);
        receipt.putLong("Time",server.overworld().getGameTime());
        for (var tag:team.getList("Players",Tag.TAG_COMPOUND)) {
            var member=(CompoundTag)tag;
            if (!member.hasUUID("Id")) continue;
            var id=member.getUUID("Id");
            waiting.computeIfAbsent(id,ignored -> new ListTag()).add(receipt.copy());
            setDirty();
            var p=server.getPlayerList().getPlayer(id);
            if (p!=null) claim(p);
        }
    }

    void claim(ServerPlayer p) {
        if (p instanceof FakePlayer || !p.isAlive() || p.isRemoved() || p.isCreative() || p.isSpectator()
                || p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())!=p) return;
        var credit=PlayerState.permanent(p);
        var list=waiting.remove(p.getUUID());
        if (list!=null) {
            setDirty();
            for (var tag:list) {
                var entry=(CompoundTag)tag;
                int tier=entry.getInt("Tier");
                if (tier<1 || tier>3 || !entry.contains("Time",Tag.TAG_LONG)) continue;
                var threat=new ThreatLedger.Threat("boss","realm_"+tier,tier);
                ThreatLedger.personalRewards(entry.getLong("Time"),threat,p,entry.getBoolean("First"),
                        entry.getInt("Stage"),stack -> {
                    String key=stack.is(Items.EMERALD)?EMERALDS:ECHO;
                    credit.putInt(key,(int)Math.min(Integer.MAX_VALUE,(long)Math.max(0,credit.getInt(key))+stack.getCount()));
                });
            }
        }
        unpack(p,credit,EMERALDS,Items.EMERALD);
        unpack(p,credit,ECHO,ExpeditionItems.ECHO_SHARD.get());
    }

    private static void unpack(ServerPlayer p,CompoundTag credit,String key,net.minecraft.world.item.Item item) {
        int due=credit.getInt(key);
        if (due<=0) return;
        var stack=new ItemStack(item,Math.min(64,due));
        int count=stack.getCount();
        p.getInventory().add(stack);
        int left=due-count+stack.getCount();
        if (left==0) credit.remove(key);
        else if (left<due) credit.putInt(key,left);
    }

    @Override public CompoundTag save(CompoundTag root,HolderLookup.Provider registries) {
        var list=new ListTag();
        waiting.forEach((id,receipts)->{
            var entry=new CompoundTag();
            entry.putUUID("Player",id);
            entry.put("Receipts",receipts.copy());
            list.add(entry);
        });
        root.put("Waiting",list);
        return root;
    }

    private static RealmPrizes load(CompoundTag root,HolderLookup.Provider registries) {
        var data=new RealmPrizes();
        for (var tag:root.getList("Waiting",Tag.TAG_COMPOUND)) {
            var entry=(CompoundTag)tag;
            if (entry.hasUUID("Player")) data.waiting.put(entry.getUUID("Player"),entry.getList("Receipts",Tag.TAG_COMPOUND));
        }
        return data;
    }
}
