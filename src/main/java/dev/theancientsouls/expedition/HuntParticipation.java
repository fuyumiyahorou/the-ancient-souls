package dev.theancientsouls.expedition;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only a real hit can start a hunt. A recent hit survives unloading and a non-player finisher. */
final class HuntParticipation {
    static final String KEY=MOD_ID+":hunt_participation";
    private static final long QUIET=600;
    private static final int LIMIT=64;
    private HuntParticipation() {}

    static boolean valid(ServerPlayer p,ServerLevel level,Mob mob) {
        return p!=null && !(p instanceof FakePlayer) && !p.isCreative() && !p.isSpectator()
                && p.level()==level && p.isAlive() && !p.isRemoved()
                && level.getServer().getPlayerList().getPlayer(p.getUUID())==p && !p.isAlliedTo(mob);
    }

    private static long now(ServerLevel level) { return level.getServer().overworld().getGameTime(); }

    private static boolean nearby(ServerPlayer p,Mob mob) {
        int range=mob instanceof EnderDragon ? 192 : 96;
        return mob.distanceToSqr(p)<=range*range;
    }

    static void contact(ServerLevel level,Mob mob,ServerPlayer p) {
        var root=mob.getPersistentData();
        var record=root.getCompound(KEY);
        if (!belongs(record,mob)) {
            record=new CompoundTag();
            record.putUUID("Mob",mob.getUUID());
            root.put(KEY,record);
        }
        record.putLong("Hit",now(level));
        record.remove("Proxy");
        var members=record.getList("Players",Tag.TAG_COMPOUND);
        if (members.size()>LIMIT) members=new ListTag();
        for (int i=members.size()-1;i>=0;i--) {
            var old=members.getCompound(i);
            if (!old.hasUUID("Id") || p.getUUID().equals(old.getUUID("Id"))) members.remove(i);
        }
        if (members.size()==LIMIT) members.remove(0);
        var member=new CompoundTag();
        member.putUUID("Id",p.getUUID());
        members.add(member);
        record.put("Players",members);
    }

    private static boolean belongs(CompoundTag record,Mob mob) {
        return record.hasUUID("Mob") && mob.getUUID().equals(record.getUUID("Mob"))
                && record.contains("Hit",Tag.TAG_LONG);
    }

    record Claim(ServerPlayer recipient) {}

    static Claim active(ServerLevel level,Mob mob) {
        return active(level,mob,now(level));
    }

    static Claim active(ServerLevel level,Mob mob,long time) {
        var root=mob.getPersistentData();
        if (!root.contains(KEY)) return null;
        var record=root.getCompound(KEY);
        long then=record.getLong("Hit");
        var members=record.getList("Players",Tag.TAG_COMPOUND);
        boolean quiet=time-then>=QUIET;
        if (belongs(record,mob) && then>=0 && then<=time && members.size()<=LIMIT
                && !(quiet && mob.getHealth()>=mob.getMaxHealth() && !record.getBoolean("Proxy"))) {
            boolean contributed=false;
            for (int i=members.size()-1;i>=0;i--) {
                var member=members.getCompound(i);
                if (!member.hasUUID("Id")) continue;
                contributed=true;
                UUID uuid=member.getUUID("Id");
                var player=level.getServer().getPlayerList().getPlayer(uuid);
                if (valid(player,level,mob) && nearby(player,mob)) return new Claim(player);
            }
            // A disconnected or fallen player still dealt damage, but receives no remote inventory grants.
            if (contributed && !quiet) return new Claim(null);
        }
        root.remove(KEY);
        return null;
    }

    static void checkReset(ServerLevel level,Mob mob) {
        var root=mob.getPersistentData();
        if (root.contains(KEY) && now(level)-root.getCompound(KEY).getLong("Hit")>=QUIET) active(level,mob);
    }
}
