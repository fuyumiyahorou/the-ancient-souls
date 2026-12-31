package dev.theancientsouls.abyss;

import dev.theancientsouls.abyss.fragment.FragmentPrizes;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes;
import dev.theancientsouls.bestiary.BestiaryLedger;
import dev.theancientsouls.core.PlayerState;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The gate saves deferred entitlements alongside its one-way city progress. Each player
 * saves the received totals alongside their inventory and still-unpacked personal items.
 * Re-reading an older gate snapshot cannot pay a receipt twice. */
public final class AbyssRewards {
    private static final String MAIL="DeferredRewards", RECEIVED=MOD_ID+":abyss_receipts";
    private static final String RECORDED=MOD_ID+":abyss_bestiary_receipts";
    private static final ResourceLocation FINALE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"abyss/fragment");
    private static final int FRAGMENT=8, VICTORY=9, SIZE=10;
    private record Totals(int[] prizes,int[] kills) {}
    private final Map<UUID,Totals> totals=new HashMap<>();

    public void defer(int kind, Collection<UUID> hits, Collection<ServerPlayer> present, boolean loot) {
        if (kind<0 || kind>FRAGMENT) return;
        var absent=new HashSet<>(hits);
        for (var p:present) absent.remove(p.getUUID());
        for (var id:absent) {
            var total=totals.computeIfAbsent(id,ignored->new Totals(new int[SIZE],new int[FRAGMENT+1]));
            if (total.kills[kind]<Integer.MAX_VALUE) total.kills[kind]++;
            var counts=total.prizes;
            if (loot && counts[kind]<Integer.MAX_VALUE) counts[kind]++;
            if (kind==FRAGMENT) counts[VICTORY]=1;
        }
    }

    public void claim(ServerPlayer p) {
        var total=totals.get(p.getUUID());
        if (total==null || !p.isAlive() || p.isRemoved() || p.isCreative() || p.isSpectator()) return;
        var saved=PlayerState.permanent(p);
        var recorded=saved.getIntArray(RECORDED);
        if (recorded.length!=total.kills.length) recorded=new int[total.kills.length];
        boolean updated=false;
        for (int kind=0;kind<total.kills.length;kind++) {
            int due=Math.max(0,total.kills[kind])-Math.max(0,recorded[kind]);
            if (due>0 && BestiaryLedger.abyssVictory(p,kind,due)) {
                recorded[kind]=total.kills[kind];
                updated=true;
            }
        }
        if (updated) saved.putIntArray(RECORDED,recorded);
        var counts=total.prizes;
        var received=saved.getIntArray(RECEIVED);
        if (received.length!=SIZE) received=new int[SIZE];
        boolean changed=false;
        for (int i=0;i<SIZE;i++) {
            int due=Math.max(0,counts[i])-Math.max(0,received[i]);
            if (due<=0) continue;
            if (i==VICTORY) {
                var advancement=p.serverLevel().getServer().getAdvancements().get(FINALE);
                if (advancement==null) continue;
                p.getAdvancements().award(advancement,"victory");
            } else if (i==FRAGMENT) FragmentPrizes.queue(p,due);
            else ExpeditionHeroes.queue(p,i,due);
            received[i]=counts[i];
            changed=true;
        }
        if (changed) saved.putIntArray(RECEIVED,received);
    }

    public void save(CompoundTag root) {
        var list=new ListTag();
        totals.forEach((id,total)->{
            var entry=new CompoundTag();
            entry.putUUID("Player",id);
            entry.putIntArray("Totals",total.prizes.clone());
            entry.putIntArray("Bestiary",total.kills.clone());
            list.add(entry);
        });
        root.put(MAIL,list);
    }

    public void load(CompoundTag root) {
        totals.clear();
        for (var tag:root.getList(MAIL,Tag.TAG_COMPOUND)) {
            var entry=(CompoundTag)tag;
            var counts=entry.getIntArray("Totals");
            if (counts.length!=SIZE || !entry.hasUUID("Player")) continue;
            // Older gates recorded only absent players' deferred prizes. An old finale
            // advancement also proves at least one fragment kill with drops disabled.
            var kills=entry.getIntArray("Bestiary");
            if (!entry.contains("Bestiary")) {
                kills=Arrays.copyOf(counts,FRAGMENT+1);
                if (counts[VICTORY]>0) kills[FRAGMENT]=Math.max(1,kills[FRAGMENT]);
            }
            if (kills.length!=FRAGMENT+1) kills=new int[FRAGMENT+1];
            totals.putIfAbsent(entry.getUUID("Player"),new Totals(counts.clone(),kills.clone()));
        }
    }
}
