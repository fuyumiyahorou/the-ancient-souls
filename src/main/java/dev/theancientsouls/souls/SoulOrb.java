package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import java.util.ArrayList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

public final class SoulOrb extends Entity {
    private static final EntityTypeTest<Entity, SoulOrb> ORBS = EntityTypeTest.forClass(SoulOrb.class);
    private static final int LIFETIME = 6000;
    private static final int RANGE = 7;
    // Server-thread hints only. IDs cannot retain a world, and collisions always fall back to a local query.
    private static final ThreadLocal<DropSites> SITES = ThreadLocal.withInitial(DropSites::new);
    private int value, age, searchDelay;
    private Vec3 lastMergePos;

    public SoulOrb(EntityType<? extends SoulOrb> type, Level world) {
        super(type, world);
        noPhysics = true;
    }

    public static void drop(ServerLevel world, Vec3 position, int count) {
        drop(world, position, count, SITES.get());
    }

    static void drop(ServerLevel world, Vec3 position, int count, DropSites sites) {
        if (count <= 0) return;
        // A full stack cannot fit in any live orb. Leave the partial-stack hint available.
        if (count < Integer.MAX_VALUE) {
            if (sites.mergeRecent(world, position, count)) return;
            var matches = new ArrayList<SoulOrb>(1);
            world.getEntities(ORBS, bounds(position), orb -> orb.canAdd(count), matches, 1);
            if (!matches.isEmpty()) {
                var target = matches.getFirst();
                target.addDrop(count);
                sites.remember(position, target);
                return;
            }
        }
        SoulOrb orb = new SoulOrb(Souls.ORB.get(), world);
        orb.value = count;
        orb.setPos(position);
        if (world.addFreshEntity(orb) && count < Integer.MAX_VALUE) sites.remember(position, orb);
    }

    // A successful deposit takes at most three ID lookups and no section search.
    static boolean mergeRecent(ServerLevel world, Vec3 position, int count) {
        return count > 0 && SITES.get().mergeRecent(world, position, count);
    }

    static final class DropSites {
        private final int[] ids;
        private final int[] previous;
        private int last;

        DropSites() {
            // At eight-block floor spacing the hash advances by 248. Retain its high
            // bits so stacked farms don't repeatedly evict lower floors. 16 KiB/thread.
            this(2048);
        }

        DropSites(int capacity) {
            if (capacity <= 0 || Integer.bitCount(capacity) != 1) throw new IllegalArgumentException("capacity");
            ids = new int[capacity];
            previous = new int[capacity];
        }

        private boolean mergeRecent(ServerLevel world, Vec3 position, int count) {
            var target = find(world, position, count);
            if (target == null) return false;
            target.addDrop(count);
            remember(position, target);
            return true;
        }

        private int slot(Vec3 pos) {
            return (Mth.floor(pos.x) + (Mth.floor(pos.z) << 4) + 31 * Mth.floor(pos.y)) & (ids.length - 1);
        }

        private void remember(Vec3 pos, SoulOrb orb) {
            int index = slot(pos);
            last = orb.getId();
            if (ids[index] != last) {
                previous[index] = ids[index];
                ids[index] = last;
            }
        }

        private SoulOrb find(ServerLevel world, Vec3 pos, int count) {
            // Preserve the last-drop shortcut even if the kill position straddles a block edge.
            var recent = candidate(world, last, pos, count);
            if (recent != null) return recent;
            int index = slot(pos);
            if (ids[index] != last) {
                var primary = candidate(world, ids[index], pos, count);
                if (primary != null) return primary;
            }
            int id = previous[index];
            return id == last ? null : candidate(world, id, pos, count);
        }

        private SoulOrb candidate(ServerLevel world, int id, Vec3 pos, int count) {
            if (id == 0 || !(world.getEntity(id) instanceof SoulOrb orb) || orb.level() != world
                    || !orb.canAdd(count)) return null;
            return orb.getBoundingBox().intersects(pos.x - 1, pos.y - 1, pos.z - 1,
                    pos.x + 1, pos.y + 1, pos.z + 1) ? orb : null;
        }
    }

    private static AABB bounds(Vec3 pos) {
        return AABB.ofSize(pos, 2, 2, 2);
    }

    private boolean active() {
        return !isRemoved() && value > 0 && age < LIFETIME;
    }

    private boolean canAdd(int count) {
        return active() && value <= Integer.MAX_VALUE - count;
    }

    private void addDrop(int count) {
        value += count;
        age = 0;
    }

    private void mergeNearby(ServerLevel world) {
        // Collect first. Discarding during the entity-section traversal mutates its backing list.
        lastMergePos = position();
        for (SoulOrb other : world.getEntities(ORBS, bounds(position()), orb -> orb != this && orb.canAdd(1))) {
            if (!other.active()) continue;
            // Pack even stacks larger than half the integer limit. A full orb never donates back.
            int transfer = Math.min(Integer.MAX_VALUE - value, other.value);
            value += transfer;
            age = Math.min(age, other.age);
            other.value -= transfer;
            if (other.value == 0) other.discard();
            else other.lastMergePos = null;
            if (value == Integer.MAX_VALUE) break;
        }
    }

    ServerPlayer nearestCollector(ServerLevel world) {
        var players = world.players();
        if (players.isEmpty()) return null;
        if (players.size() > 64) return nearestInSections(world);
        return nearest(players, players.size() > 16 ? world : null);
    }

    ServerPlayer nearestInSections(ServerLevel world) {
        return nearest(world.getEntitiesOfClass(ServerPlayer.class,
                AABB.ofSize(position(), RANGE * 2, RANGE * 2, RANGE * 2)), null);
    }

    private ServerPlayer nearest(java.util.List<ServerPlayer> candidates, ServerLevel resolveTie) {
        ServerPlayer nearest = null;
        double best = RANGE * RANGE;
        boolean tied = false;
        for (ServerPlayer player : candidates) {
            double distance = distanceToSqr(player);
            if (distance > best || distance == best && (resolveTie == null || nearest == null)
                    || !player.isAlive() || player.isSpectator() || player instanceof FakePlayer
                    || !Souls.connected(player)
                    || PlayerState.souls(player) == Integer.MAX_VALUE) continue;
            tied = distance == best;
            nearest = player;
            best = distance;
        }
        // The previous section query determined equal-distance pickup order above 16 players.
        return tied ? nearestInSections(resolveTie) : nearest;
    }

    @Override public void tick() {
        if (isRemoved()) return;
        super.tick();
        if (!(level() instanceof ServerLevel world)) {
            if ((tickCount & 1) == 0) level().addParticle(ParticleTypes.SOUL_FIRE_FLAME,
                getX(), getY() + 0.08 * Math.sin(tickCount * 0.15), getZ(), 0, 0.007, 0);
            return;
        }
        ++age;
        if (!active()) {
            discard();
            return;
        }
        // Incoming and reloaded orbs scan on the usual 16-tick schedule. A stationary orb
        // only needs the occasional recheck for neighbours across ticking chunk boundaries.
        int phase = tickCount + getId();
        if ((phase & 15) == 0 && value < Integer.MAX_VALUE
                && ((phase & 127) == 0 || !position().equals(lastMergePos))) mergeNearby(world);
        if (searchDelay > 0) {
            --searchDelay;
            return;
        }
        ServerPlayer p = nearestCollector(world);
        searchDelay = p == null ? 9 : 1;
        if (p == null) return;
        Vec3 toward = p.position().add(0, p.getBbHeight() * 0.45, 0).subtract(position());
        if (toward.lengthSqr() > 1.0) {
            setPos(position().add(toward.normalize().scale(0.42)));
            return;
        }
        int balance = Math.max(0, PlayerState.souls(p));
        int collected = Math.min(value, Integer.MAX_VALUE - balance);
        value -= collected;
        lastMergePos = null;
        int bonus = SoulCatchUp.bonus(p, collected, Integer.MAX_VALUE - balance - collected);
        PlayerState.setSouls(p, balance + collected + bonus);
        Milestone.SOUL.mark(p);
        if (value == 0) discard();
        level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.3F, 1.5F);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("SoulValue", value);
        tag.putInt("Age", age);
    }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        value = Math.max(0, tag.getInt("SoulValue"));
        age = Math.clamp(tag.getInt("Age"), 0, LIFETIME);
        searchDelay = 0;
        lastMergePos = null;
    }
}
