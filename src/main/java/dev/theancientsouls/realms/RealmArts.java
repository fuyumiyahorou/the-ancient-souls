package dev.theancientsouls.realms;

import dev.theancientsouls.delve.DelveBoss;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Server-owned casts. Only players present for the initial tell can be struck. */
public final class RealmArts {
    private static final String KEY = MOD_ID + ":realm_cast";
    private static final DustParticleOptions SAFE = new DustParticleOptions(new Vector3f(.1f, 1, .84f), 1.5f);
    private static final DustParticleOptions DANGER = new DustParticleOptions(new Vector3f(1, .19f, .08f), 1.5f);

    private RealmArts() {}

    // A count of zero gives one particle with the supplied velocity, without random spread.
    static void verticalCue(ServerLevel level, ServerPlayer viewer, boolean rise) {
        for (int i=0;i<4;i++) {
            double angle=i*Math.PI/2;
            level.sendParticles(viewer,ParticleTypes.END_ROD,false,
                    viewer.getX()+Math.cos(angle),viewer.getY()+(rise?.25:1.7),viewer.getZ()+Math.sin(angle),
                    0,0,rise?1:-1,0,.14);
        }
    }

    private enum Move {
        PRESSURE(SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_INSIDE, SoundEvents.CONDUIT_ATTACK_TARGET),
        CURRENT(SoundEvents.WATER_AMBIENT, SoundEvents.DOLPHIN_SPLASH),
        HEAT(SoundEvents.LAVA_POP, SoundEvents.ANVIL_LAND),
        QUENCH(SoundEvents.FIRE_EXTINGUISH, SoundEvents.LAVA_EXTINGUISH),
        GRAVITY(SoundEvents.BEACON_POWER_SELECT, SoundEvents.END_GATEWAY_SPAWN),
        ORBIT(SoundEvents.AMETHYST_BLOCK_CHIME, SoundEvents.ENDERMAN_TELEPORT);

        final SoundEvent tell, hit;

        Move(SoundEvent tell, SoundEvent hit) {
            this.tell = tell;
            this.hit = hit;
        }

        static Move select(int rank, int step) {
            boolean first = (step & 1) == 0;
            return switch (rank) {
                case 4 -> first ? PRESSURE : CURRENT;
                case 5 -> first ? HEAT : QUENCH;
                case 6 -> first ? GRAVITY : ORBIT;
                default -> throw new IllegalArgumentException("Unknown realm boss " + rank);
            };
        }
    }

    /** Only reveal a committed tell. HP may cross one half while a previous tell is still playing. */
    public static dev.theancientsouls.combat.BattleSight.Cast current(DelveBoss boss) {
        var state=boss.getPersistentData().getCompound(KEY);
        if (boss.windup()<=0 || !state.contains("Party",Tag.TAG_COMPOUND)) return null;
        var cast=state;
        if (cast.getInt("Rank")!=boss.rank() || cast.getLong("Room")!=boss.home().asLong()) return null;
        int duration=cast.getBoolean("Intense") ? 30 : 36;
        if (boss.windup()>duration) return null;
        var art=Move.select(boss.rank(),state.getInt("Step") & 3);
        return new dev.theancientsouls.combat.BattleSight.Cast(art.name(),boss.windup(),duration);
    }

    public static void tick(DelveBoss boss) {
        if (boss.level() instanceof ServerLevel level) advance(boss, level.players());
    }

    public static void interrupt(DelveBoss boss) {
        if (boss.rank() < 4 || boss.rank() > 6) return;
        var state = boss.getPersistentData().getCompound(KEY);
        if (state.contains("Party")) {
            state.remove("Party");
            state.putInt("Recovery", 20);
        }
        boss.setWindup(0);
    }

    private static boolean eligible(DelveBoss boss, Player p) {
        return boss.validTarget(p) && !p.isAlliedTo(boss) && !boss.isAlliedTo(p);
    }

    private static boolean visible(DelveBoss boss, Player p) {
        var path = new ClipContext(boss.position().add(0, .9, 0), p.position().add(0, .9, 0),
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, boss);
        return boss.hasLineOfSight(p) && boss.level().clip(path).getType() == HitResult.Type.MISS;
    }

    private static CompoundTag lockTargets(DelveBoss boss, List<? extends Player> players) {
        var party = new CompoundTag();
        for (var p : players) {
            if (!eligible(boss, p) || !visible(boss, p)) continue;
            var mark = new CompoundTag();
            mark.putInt("Session", p.getId());
            mark.putDouble("X", p.getX());
            mark.putDouble("Z", p.getZ());
            party.put(p.getStringUUID(), mark);
        }
        return party;
    }

    static void advance(DelveBoss boss, List<? extends Player> players) {
        if (boss.rank() < 4 || boss.rank() > 6 || !(boss.level() instanceof ServerLevel level)) return;
        if (!boss.isAlive() || boss.isNoAi() || level.getDifficulty() == Difficulty.PEACEFUL || !boss.inside(boss.position())) {
            interrupt(boss);
            return;
        }
        var data = boss.getPersistentData();
        if (!data.contains(KEY, Tag.TAG_COMPOUND)) data.put(KEY, new CompoundTag());
        var state = data.getCompound(KEY);
        int ticks = boss.windup();
        boolean start = ticks == 0;
        if (start && state.getInt("Recovery") > 0) {
            state.putInt("Recovery", state.getInt("Recovery") - 1);
            return;
        }
        int step = state.getInt("Step") & 3;
        var move = Move.select(boss.rank(), step);
        if (start) {
            boolean intense = boss.secondPhase();
            var party = lockTargets(boss, players);
            if (party.isEmpty()) {
                state.putInt("Recovery", 10);
                return;
            }
            state.put("Party", party);
            state.putBoolean("Intense", intense);
            state.putLong("Room", boss.home().asLong());
            state.putInt("Rank", boss.rank());
            ticks = intense ? 30 : 36;
        } else ticks--;
        if (state.getInt("Rank") != boss.rank() || state.getLong("Room") != boss.home().asLong()
                || !state.contains("Party", Tag.TAG_COMPOUND)) {
            interrupt(boss);
            return;
        }
        boss.getNavigation().stop();
        boss.setWindup(ticks);
        if (!start && ticks != 20 && ticks != 10 && ticks != 4 && ticks != 0) return;
        boolean intense = state.getBoolean("Intense");
        var party = state.getCompound("Party");
        var center = boss.home().getBottomCenter();
        if (ticks == 0) {
            state.remove("Party");
            state.putInt("Step", (step + 1) & 3);
            state.putInt("Recovery", intense ? 42 : 58);
            boss.swing(InteractionHand.MAIN_HAND, true);
            boss.playSound(move.hit, 1, 1);
        } else {
            boss.chargeEyes(level,switch (boss.rank()) {
                case 4 -> ParticleTypes.BUBBLE_POP;
                case 5 -> ParticleTypes.SMALL_FLAME;
                default -> ParticleTypes.END_ROD;
            });
            if (start || ticks == 4) boss.playSound(move.tell, 1.2f, start ? .75f : 1.35f);
            if (move != Move.PRESSURE && move != Move.HEAT) {
                // Cyan dots are safe ground. Do not replace the room's floor or add fluids.
                for (int x = -6; x <= 6; x += 2) for (int z = -6; z <= 6; z += 2)
                    if (sheltered(move, intense, step >= 2, x, z))
                        level.sendParticles(SAFE, center.x + x, center.y + .18, center.z + z, 4, .2, .04, .2, 0);
            }
        }
        for (var p : players) {
            if (!eligible(boss, p) || !party.contains(p.getStringUUID())) continue;
            var mark = party.getCompound(p.getStringUUID());
            if (p.getId() != mark.getInt("Session")) continue;
            double x = p.getX() - center.x, z = p.getZ() - center.z;
            boolean safe = switch (move) {
                case PRESSURE -> {
                    if (ticks == 10) mark.putBoolean("Braced", p.isShiftKeyDown());
                    if (ticks == 4 && !p.isShiftKeyDown()) mark.putBoolean("Braced", false);
                    yield p.isShiftKeyDown() && (!intense || ticks > 10 || mark.getBoolean("Braced"));
                }
                case HEAT -> Math.hypot(p.getX() - mark.getDouble("X"), p.getZ() - mark.getDouble("Z"))
                    <= (intense ? .8 : 1.6);
                default -> sheltered(move, intense, step >= 2, x, z);
            };
            if (ticks > 0) {
                if (p instanceof ServerPlayer viewer) {
                    if (move==Move.PRESSURE) verticalCue(level,viewer,false);
                    if (move==Move.HEAT) {
                        // Heat belongs to each player separately. Only show their own safe circle.
                        double radius=intense?.8:1.6;
                        for (int i=0;i<8;i++) {
                            double angle=i*Math.PI/4;
                            level.sendParticles(viewer,SAFE,false,mark.getDouble("X")+radius*Math.cos(angle),
                                    center.y+.15,mark.getDouble("Z")+radius*Math.sin(angle),2,.035,.03,.035,0);
                        }
                    }
                    level.sendParticles(viewer, safe ? SAFE : DANGER, false, p.getX(), p.getY() + .32, p.getZ(),
                        10, .34, .16, .34, 0);
                }
            } else if (!safe && visible(boss, p)) {
                strike(level, boss, p, move, step >= 2, x, z);
                if (!boss.isAlive()) break;
            }
        }
    }

    private static boolean sheltered(Move move, boolean intense, boolean flip, double x, double z) {
        return switch (move) {
            case CURRENT -> (flip ? -x : x) <= (intense ? -1 : 0);
            case QUENCH -> Math.abs(flip ? z : x) <= (intense ? 1 : 2);
            case GRAVITY -> x*x + z*z <= (intense ? 6.25 : 12.25);
            case ORBIT -> (flip ? -x*z : x*z) >= 0 && (!intense || Math.min(Math.abs(x), Math.abs(z)) >= .75);
            default -> throw new IllegalArgumentException("Not a floor pattern");
        };
    }

    private static void strike(ServerLevel level, DelveBoss boss, Player p, Move move, boolean flip, double x, double z) {
        var source = boss.rank() == 5
            ? new net.minecraft.world.damagesource.DamageSource(level.damageSources().inFire().typeHolder(), boss)
            : level.damageSources().mobAttack(boss);
        var before = p.getDeltaMovement();
        boolean grounded = p.onGround();
        // One ordinary hit, never a forced kill. At maximum pressure and on hard
        // difficulty even an unarmoured hit stays below a healthy head's 8 HP.
        if (!p.hurt(source, 3f) || !p.isAlive() || p.isPassenger()) return;
        Vec3 push = switch (move) {
            case CURRENT -> new Vec3(flip ? 1 : -1, 0, 0);
            case GRAVITY -> new Vec3(-x, 0, -z);
            case ORBIT -> new Vec3(-z - .5*x, 0, x - .5*z);
            default -> Vec3.ZERO;
        };
        push = push.normalize();
        // Replace, never stack on top of, vanilla knockback. No teleport or vertical launch.
        if (grounded && push.lengthSqr() > 0 && safePath(level, boss, p, push))
            p.setDeltaMovement(.3 * push.x, before.y, .3 * push.z);
        else p.setDeltaMovement(before);
        p.hurtMarked = true;
    }

    private static boolean safePath(ServerLevel level, DelveBoss boss, Player p, Vec3 direction) {
        for (int step = 1; step <= 4; step++) {
            var delta = direction.scale(step * .45);
            var point = p.position().add(delta);
            var floor = BlockPos.containing(point).below();
            if (!boss.inside(point) || !level.hasChunkAt(floor) || !level.getWorldBorder().isWithinBounds(floor)) return false;
            var block = level.getBlockState(floor);
            if (!block.isFaceSturdy(level, floor, Direction.UP) || block.is(Blocks.MAGMA_BLOCK)
                    || block.is(Blocks.POWDER_SNOW) || !level.getBlockState(floor.above()).isAir()
                    || !level.noCollision(p, p.getBoundingBox().move(delta))) return false;
        }
        return true;
    }
}
