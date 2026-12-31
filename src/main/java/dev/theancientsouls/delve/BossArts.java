package dev.theancientsouls.delve;

import java.util.List;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The pattern is fixed at the tell. Moving the boss or crossing half health
 * mid-cast cannot slide or widen the already announced danger zone. */
public final class BossArts {
    private static final String KEY = MOD_ID + ":delve_arts";
    private static final DustParticleOptions STONE = dust(1f, .72f, .12f);
    private static final DustParticleOptions EMBER = dust(1f, .16f, .035f);
    private static final DustParticleOptions STAR = dust(.62f, .28f, 1f);

    private BossArts() {}

    private static DustParticleOptions dust(float r, float g, float b) {
        return new DustParticleOptions(new Vector3f(r, g, b), 1.45f);
    }

    private enum Art {
        FAULT(6, SoundEvents.IRON_GOLEM_ATTACK, SoundEvents.ANVIL_LAND, STONE),
        QUAKE(7, SoundEvents.ANVIL_USE, SoundEvents.ANVIL_LAND, STONE),
        BRAND(7, SoundEvents.LAVA_POP, SoundEvents.FIRECHARGE_USE, EMBER),
        BREATH(8, SoundEvents.BLAZE_SHOOT, SoundEvents.FIRECHARGE_USE, EMBER),
        THREAD(8, SoundEvents.AMETHYST_BLOCK_CHIME, SoundEvents.AMETHYST_BLOCK_BREAK, STAR),
        GAZE(9, SoundEvents.ENDERMAN_STARE, SoundEvents.WARDEN_SONIC_BOOM, STAR);

        final int damage;
        final SoundEvent tell, strike;
        final DustParticleOptions color;

        Art(int damage, SoundEvent tell, SoundEvent strike, DustParticleOptions color) {
            this.damage = damage;
            this.tell = tell;
            this.strike = strike;
            this.color = color;
        }

        static Art next(int rank, int step) {
            boolean first = (step & 1) == 0;
            return switch (rank) {
                case 1 -> first ? FAULT : QUAKE;
                case 2 -> first ? BRAND : BREATH;
                default -> first ? THREAD : GAZE;
            };
        }
    }

    /** Only reveal a committed tell. HP may cross one half while a previous tell is still playing. */
    public static dev.theancientsouls.combat.BattleSight.Cast current(DelveBoss boss) {
        var state=boss.getPersistentData().getCompound(KEY);
        if (boss.windup()<=0 || !state.contains("Cast",Tag.TAG_COMPOUND)) return null;
        var cast=state.getCompound("Cast");
        if (cast.getInt("Rank")!=boss.rank() || cast.getLong("Room")!=boss.home().asLong()) return null;
        int duration=cast.getBoolean("Intense") ? 30 : 36;
        if (boss.windup()>duration) return null;
        var art=Art.next(boss.rank(),state.getInt("Step") & 3);
        return new dev.theancientsouls.combat.BattleSight.Cast(art.name(),boss.windup(),duration);
    }

    public static void tick(DelveBoss boss) {
        if (boss.level() instanceof ServerLevel level) advance(boss, level.players());
    }

    /** Called on arena suspension, including when no-AI skips the normal AI tick. */
    public static void interrupt(DelveBoss boss) {
        var state = boss.getPersistentData().getCompound(KEY);
        if (state.contains("Cast")) {
            state.remove("Cast");
            state.putInt("Rest", 20);
        }
        if (boss.windup() != 0) boss.setWindup(0);
    }

    private static boolean participant(DelveBoss boss, Player player) {
        return boss.validTarget(player) && !boss.isAlliedTo(player) && !player.isAlliedTo(boss);
    }

    private static boolean clear(DelveBoss boss, Player player) {
        if (!boss.hasLineOfSight(player)) return false;
        // A tall boss can see over a two-block barricade. Require a clear torso
        // path too so the floor attack cannot pass through that barricade.
        var ray = new ClipContext(boss.position().add(0, 1, 0), player.position().add(0, .9, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, boss);
        return boss.level().clip(ray).getType() == HitResult.Type.MISS;
    }

    static void advance(DelveBoss boss, List<? extends Player> players) {
        if (!(boss.level() instanceof ServerLevel level) || !boss.isAlive() || boss.isNoAi()
                || level.getDifficulty() == Difficulty.PEACEFUL || !boss.inside(boss.position())) {
            interrupt(boss);
            return;
        }
        var data = boss.getPersistentData();
        if (!data.contains(KEY, Tag.TAG_COMPOUND)) data.put(KEY, new CompoundTag());
        var state = data.getCompound(KEY);
        int remaining = boss.windup();
        int step = state.getInt("Step") & 3;
        var art = Art.next(boss.rank(), step);
        boolean starting = remaining <= 0;
        if (starting) {
            int rest = state.getInt("Rest");
            if (rest > 0) {
                state.putInt("Rest", rest - 1);
                return;
            }
            // Only take the list of current targets when committing to a new cast.
            var visible = players.stream().filter(p -> participant(boss, p) && clear(boss, p))
                .sorted(java.util.Comparator.comparingDouble(p -> p == boss.getTarget() ? -1 : boss.distanceToSqr(p)))
                .limit(art == Art.BRAND ? 3 : 1).toList();
            if (visible.isEmpty()) {
                state.putInt("Rest", 10);
                return;
            }
            remaining = boss.secondPhase() ? 30 : 36;
            state.put("Cast", lock(boss, visible));
        } else remaining--;

        var cast = state.getCompound("Cast");
        if (cast.getInt("Rank") != boss.rank() || cast.getLong("Room") != boss.home().asLong()
                || cast.getInt("Count") < 1 || cast.getInt("Count") > 3) {
            interrupt(boss);
            return;
        }
        boss.getNavigation().stop();
        boss.setWindup(remaining);
        if (!starting && remaining != 20 && remaining != 10 && remaining != 4 && remaining != 0) return;
        boolean intense = cast.getBoolean("Intense");
        if (remaining == 0) {
            // Commit before hurt callbacks. Reloading this entity cannot replay the strike.
            state.remove("Cast");
            state.putInt("Step", (step + 1) & 3);
            state.putInt("Rest", intense ? 38 : 54);
            boss.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
            boss.playSound(art.strike, 1.15f, 1);
        } else if (starting || remaining == 4) {
            boss.playSound(art.tell, 1.1f, starting ? .8f : 1.35f);
        }
        var pattern = new Pattern(art, intense, step == 2, cast);
        if (remaining > 0) {
            if (art!=Art.GAZE) boss.chargeEyes(level,art.color);
            pattern.paint(level, boss);
        }
        for (var p : players) {
            if (!participant(boss, p)) continue;
            if (!pattern.threatens(boss, p) || !clear(boss, p)) continue;
            if (remaining > 0) {
                if (p instanceof ServerPlayer viewer)
                    level.sendParticles(viewer, art.color, false, p.getX(), p.getY() + .28, p.getZ(), 9, .3, .18, .3, 0);
            } else {
                // One hit per player, even when several brands or threads overlap.
                DamageSource source = boss.rank() == 2
                    ? new DamageSource(level.damageSources().inFire().typeHolder(), boss)
                    : level.damageSources().mobAttack(boss);
                p.hurt(source, art.damage);
                if (!boss.isAlive()) break;
            }
        }
    }

    private static CompoundTag lock(DelveBoss boss, List<? extends Player> targets) {
        var cast = new CompoundTag();
        cast.putInt("Rank", boss.rank());
        cast.putLong("Room", boss.home().asLong());
        cast.putBoolean("Intense", boss.secondPhase());
        cast.putDouble("X", boss.getX());
        cast.putDouble("Z", boss.getZ());
        cast.putInt("Count", targets.size());
        for (int i = 0; i < targets.size(); i++) {
            cast.putDouble("X" + i, targets.get(i).getX());
            cast.putDouble("Z" + i, targets.get(i).getZ());
        }
        return cast;
    }

    private static final class Pattern {
        final Art art;
        final boolean intense, turn;
        final double x, z, forwardX, forwardZ;
        final Vec3[] marks;

        Pattern(Art art, boolean intense, boolean turn, CompoundTag cast) {
            this.art = art;
            this.intense = intense;
            this.turn = turn;
            x = cast.getDouble("X");
            z = cast.getDouble("Z");
            marks = new Vec3[cast.getInt("Count")];
            for (int i = 0; i < marks.length; i++)
                marks[i] = new Vec3(cast.getDouble("X" + i), 0, cast.getDouble("Z" + i));
            double dx = marks[0].x - x, dz = marks[0].z - z;
            double distance = Math.hypot(dx, dz);
            forwardX = distance > .01 ? dx / distance : 0;
            forwardZ = distance > .01 ? dz / distance : 1;
        }

        boolean threatens(DelveBoss boss, Player player) {
            if (art == Art.GAZE) {
                var sight = boss.getEyePosition().subtract(player.getEyePosition()).normalize();
                return player.getLookAngle().dot(sight) >= (intense ? -.15 : .35);
            }
            if (art == Art.QUAKE && player.getY() > boss.home().getY() + .7) return false;
            return danger(player.getX(), player.getZ());
        }

        boolean danger(double px, double pz) {
            double dx = px - x, dz = pz - z;
            double forward = dx * forwardX + dz * forwardZ;
            double d2 = dx * dx + dz * dz;
            return switch (art) {
                case FAULT -> {
                    double side = Math.abs(dx * forwardZ - dz * forwardX);
                    yield forward >= 0 && forward <= 9 && (side <= .9 || intense && Math.abs(side - 3) <= .75);
                }
                case QUAKE -> d2 >= 1.8 * 1.8 && d2 <= 4.5 * 4.5 || intense && d2 >= 5.8 * 5.8 && d2 <= 8 * 8;
                case BRAND -> {
                    boolean inside = false;
                    for (var point : marks)
                        if (point.distanceToSqr(px, 0, pz) <= (intense ? 4.84 : 2.56)) inside = true;
                    yield inside;
                }
                case BREATH -> d2 <= 81 && (intense ? Math.abs(forward) : forward) >= Math.sqrt(d2) * .78;
                case THREAD -> {
                    double a = px - marks[0].x, b = pz - marks[0].z;
                    yield Math.abs(Math.IEEEremainder(turn ? b : a, 4)) <= .75 || intense && Math.abs(turn ? a : b) <= .75;
                }
                case GAZE -> false;
            };
        }

        void paint(ServerLevel level, DelveBoss boss) {
            if (art == Art.GAZE) {
                level.sendParticles(ParticleTypes.END_ROD, boss.getX(), boss.getEyeY(), boss.getZ(), 18, .32, .12, .32, .03);
                return;
            }
            var center = boss.home().getBottomCenter();
            // Same predicate as impact. Sample the floor only on the four warning beats.
            for (int row = -6; row <= 6; row++)
                for (int col = -6; col <= 6; col++)
                    if (danger(center.x + col, center.z + row))
                        level.sendParticles(art.color, center.x + col, center.y + .15, center.z + row, 2, .13, .03, .13, 0);
        }
    }
}
