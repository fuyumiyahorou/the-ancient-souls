package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;
import static net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.*;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.world.Climate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Automated pathfinding on loaded terrain, client movement, survival actions
 * and server-side menu clicks. No initial items, teleport, manual world
 * placement, biome replacement or time manipulation in opening mode.
 */
final class OpeningCheck {
    private enum Stage { FORAGE, TABLE, AXE, PICK, BANDAGE, FIRE, WATER, FIBER, TIMBER, BED, SET_BED, SUPPLY, DEPOT, HUNT, RUIN, MINE_SITE, MINING, FINISH, COOL, SHOVEL_LOG, SHOVEL, SNOW, MELT }
    static final boolean MELT = Boolean.getBoolean("tas.meltOpening");
    private static final boolean HUNT = Boolean.getBoolean("tas.huntingOpening");
    private static final boolean RUIN = Boolean.getBoolean("tas.ruinOpening");
    private static final boolean MINE = RUIN || HUNT || Boolean.getBoolean("tas.miningOpening") || OpeningMetrics.SAMPLE;
    static final boolean CAUTIOUS = Boolean.getBoolean("tas.cautiousOpening")
            && "opening".equals(System.getProperty("tas.saveCheck"));
    // The hunting and exploration trials have their own scouting and supply plans.
    private static final boolean SURFACE_WATER = Boolean.getBoolean("tas.surfaceWater");
    private static final boolean GUARDED_FORAGE = CAUTIOUS && MINE && !HUNT && !RUIN;
    private static boolean spareMade, withdrawing;
    private static long nextAid;
    private static boolean seekFiber;
    private static volatile Consumer<ServerPlayer> finishAid;
    private static BlockPos lastShooter;
    private static long nextLook, forgetShooter;
    private static Stage stage = Stage.FORAGE;
    private static final ArrayDeque<BlockPos> route = new ArrayDeque<>();
    private record Crossing(BlockPos from, BlockPos to) {}
    private static final Set<Crossing> blockedCrossings = new HashSet<>();
    private static BlockPos lastStep;
    private static final List<BlockPos> surveyed = new ArrayList<>();
    private static final Set<BlockPos> missed = new HashSet<>();
    private static CompletableFuture<Void> task;
    private static RuntimeException failure;
    private static BlockPos target, table, fire;
    private static int ticks, wait = 25, progress, action, pickups;
    private static long start;
    private static long firstSevere = -1;
    private static volatile boolean died;
    private static volatile int threat = -1;
    private static int fighting = -1, fightTicks;
    private static BlockPos approach;
    private static int stride;
    private static volatile float temperature;
    private static Stage resume;
    private static long nextRest, restStart;
    private static int rests;
    private static BlockPos bank, drinkingBank, drinkingHole;
    private static int swimTicks, bankRetries;
    private static boolean leavingWater;
    private static boolean clearing;
    private static int obstructions;
    private static boolean started, scouting, sipping;
    private static double distance;
    private static float waterBefore;
    private static long sipBefore;
    private static Vec3 previous;
    private static final Direction[] DIRS = {Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};

    static boolean clear(Level level, BlockPos pos) {
        var s = level.getBlockState(pos);
        return s.getFluidState().isEmpty() && s.getCollisionShape(level, pos).isEmpty()
                && !s.is(Blocks.POWDER_SNOW) && !s.is(Blocks.FIRE) && !s.is(Blocks.SWEET_BERRY_BUSH);
    }

    static boolean stand(Level level, BlockPos pos) {
        var ground = level.getBlockState(pos.below());
        return ground.isFaceSturdy(level, pos.below(), Direction.UP)
                && !ground.is(Blocks.CACTUS) && !ground.is(Blocks.MAGMA_BLOCK)
                && !ground.is(Blocks.CAMPFIRE) && !ground.is(Blocks.SOUL_CAMPFIRE)
                && clear(level, pos) && clear(level, pos.above());
    }

    private static boolean water(Level level, BlockPos pos) {
        var fluid = level.getFluidState(pos);
        return fluid.isSource() && fluid.is(net.minecraft.tags.FluidTags.WATER) && level.getBlockState(pos).is(Blocks.WATER);
    }

    private static boolean replaceable(Level level, BlockPos at) {
        var state=level.getBlockState(at);
        // SnowLayerBlock allows non-snow items to replace a single layer.
        return state.is(Blocks.SNOW) ? state.getValue(SnowLayerBlock.LAYERS)==1 : state.canBeReplaced();
    }

    private static BlockPos benchSite(Level level, BlockPos here, Direction aisle) {
        if (!stand(level,here)) return null;
        BlockPos bench=null;
        int exits=0;
        for (var side : DIRS) {
            if (side==aisle) continue;
            var at=here.relative(side);
            if (!level.isLoaded(at) || !stand(level,at)) continue;
            exits++;
            if (bench==null && replaceable(level,at)) bench=at;
        }
        return exits>=2 ? bench : null;
    }

    // Reserve both placements before spending anything on the first station.
    // A one-block step can serve as the exit, but not as a placement tile.
    private static boolean campSite(Level level, BlockPos here) {
        if (!stand(level,here)) return false;
        int needed=stage==Stage.TABLE ? 2 : 1;
        int spaces=0, exits=0;
        for (var side:DIRS) {
            var at=walkingStep(level,here,side);
            if (at==null) continue;
            exits++;
            if (at.getY()==here.getY() && replaceable(level,at)) spaces++;
        }
        return spaces>=needed && exits>needed;
    }

    private static BlockPos nearby(Level level, BlockPos here, boolean stone, boolean wood) {
        if (stage==Stage.SHOVEL) return table.distManhattan(here)==1 && here.getY()==table.getY()
                ? benchSite(level,here,null) : null;
        if (stage==Stage.SNOW) return MeltOpening.snow(level,here,missed);
        if (stage==Stage.TABLE || stage==Stage.FIRE) return campSite(level,here) ? here : null;
        if (stage==Stage.COOL) {
            if (!level.canSeeSky(here) && here.distManhattan(fire)>6 && stand(level,here)) return here;
            for (var dir : DIRS) {
                var shore=here.relative(dir);
                var pool=shore.below();
                if (level.isLoaded(shore) && water(level,pool) && clear(level,shore) && clear(level,shore.above())
                        && pool.distManhattan(fire)>6 && level.getBlockState(pool.below()).isFaceSturdy(level,pool.below(),Direction.UP)
                        && !level.getBlockState(pool.below()).is(Blocks.MAGMA_BLOCK)) return pool;
            }
            return null;
        }
        if (stage == Stage.HUNT || stage == Stage.RUIN) return null;
        if (stage == Stage.MINE_SITE) return MiningOpening.hasSurfaceOre(level,here) ? here : null;
        if (stage == Stage.DEPOT) return benchSite(level,here,null);
        var state = level.getBlockState(here);
        if (stone && state.is(Materials.LOOSE_STONES.get())) return here;
        if (wood && (seekFiber ? state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.DEAD_BUSH)
                : state.is(Materials.DRY_BRANCHES.get()))) return here;
        if (stage == Stage.TIMBER || stage == Stage.SHOVEL_LOG || stage == Stage.WATER) {
            for (var dir : DIRS) {
                var at = here.relative(dir);
                if (!level.isLoaded(at)) continue;
                if (stage == Stage.TIMBER || stage == Stage.SHOVEL_LOG) {
                    if (level.getBlockState(at).is(BlockTags.LOGS_THAT_BURN) && !missed.contains(at)) return at;
                    var upper = at.above();
                    if (level.getBlockState(upper).is(BlockTags.LOGS_THAT_BURN) && !missed.contains(upper)) return upper;
                } else {
                    var below = at.below();
                    if (water(level,at) && !missed.contains(at)) return at;
                    if (missed.contains(below)) continue;
                    if (level.isEmptyBlock(at) && water(level,below)) return below;
                    if (level.getBlockState(below).is(Blocks.ICE) && water(level,below.below())) {
                        if (level.isEmptyBlock(at)) return below;
                        if (level.getBlockState(at).is(Blocks.SNOW) && !missed.contains(at)) return at;
                    }
                }
            }
        }
        if ((stage == Stage.BED || stage == Stage.SET_BED) && stand(level,here)) {
            for (Direction dir : DIRS) {
                // Leave a whole block of clearance for walking momentum. Placing
                // from an adjacent square can intersect the player's hitbox.
                var gap = here.relative(dir);
                var foot = gap.relative(dir);
                var head = foot.relative(dir);
                if (!level.isLoaded(head) || !clear(level,gap) || !clear(level,gap.above())
                        || !stand(level,foot) || !stand(level,head)
                        || !replaceable(level,foot) || !replaceable(level,head)) continue;
                if (stage == Stage.SET_BED) return foot;
                // Reserve a bench beside the player before committing to this
                // camp. Keep the bed approach and a separate exit unobstructed.
                var bench=benchSite(level,here,dir);
                if (bench!=null) return bench;
            }
        }
        return null;
    }

    // Stop collecting while unarmed. Pick a nearby cover position using only
    // the visible attacker's current eye position and the loaded walking graph.
    // The normal route follower must still walk every step, even after a hit.
    private static boolean withdraw(Minecraft mc, Vec3 eyes) {
        var p=mc.player;
        var source=p.blockPosition();
        var queue=new ArrayDeque<BlockPos>();
        var prev=new HashMap<BlockPos,BlockPos>();
        queue.add(source);
        prev.put(source,null);
        double initial=p.getEyePosition().distanceTo(eyes);
        double best=0;
        BlockPos exit=null;
        boolean screened=false;
        for (int steps=1;steps<=9 && !queue.isEmpty();steps++) {
            int breadth=queue.size();
            for (int i=0;i<breadth;i++) {
                var here=queue.removeFirst();
                for (var dir:DIRS) {
                    var next=walkingStep(mc.level,here,dir);
                    if (next==null || prev.containsKey(next)) continue;
                    var head=next.getBottomCenter().add(0,p.getEyeHeight(),0);
                    double gain=head.distanceTo(eyes)-initial;
                    if (gain<-.75) continue;
                    prev.put(next,here);
                    queue.addLast(next);
                    if (gain<1) continue;
                    boolean cover=mc.level.clip(new ClipContext(eyes,head,ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE,p)).getType()==net.minecraft.world.phys.HitResult.Type.BLOCK;
                    double score=(cover ? 20 : 0)+gain-steps*.35;
                    if (score>best) {
                        best=score;
                        exit=next;
                        screened=cover;
                    }
                }
            }
            if (screened) break;
        }
        if (exit==null) return false;
        if (action==2 && target!=null && !mc.level.isEmptyBlock(target))
            p.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                    ABORT_DESTROY_BLOCK,target,Direction.UP));
        route.clear();
        for (var pos=exit;pos!=null;pos=prev.get(pos)) route.addFirst(pos);
        lastStep=null;
        scouting=withdrawing=true;
        target=exit;
        actionReset();
        wait=0;
        System.out.println("TAS_OPEN_WITHDRAW elapsed="+(mc.level.getGameTime()-start)+" from="+source
                +" shooter="+lastShooter+" exit="+exit+" cover="+screened+" length="+route.size());
        return true;
    }

    // A sighting is remembered briefly, never updated from a hidden entity.
    // A visible archer can pin the player on a riverbank. A route reset alone leaves
    // them standing in range. Let the same escape search used for foraging seek cover.
    private static boolean watchForCover() {
        return GUARDED_FORAGE && stage==Stage.FORAGE || CAUTIOUS && MINE && !RUIN && stage==Stage.WATER;
    }

    private static void watchShooter(Minecraft mc) {
        var p=mc.player;
        long now=mc.level.getGameTime();
        if (now>=forgetShooter) lastShooter=null;
        if (target==null || route.isEmpty()) withdrawing=false;
        if (withdrawing || now<nextLook || !p.onGround()) return;
        nextLook=now+4;
        double nearest=32*32;
        Vec3 eyes=null;
        for (var mob:mc.level.getEntitiesOfClass(Monster.class,p.getBoundingBox().inflate(32),
                m->m instanceof RangedAttackMob && m.isAlive())) {
            double d=p.distanceToSqr(mob);
            if (d>=nearest || mob.isInvisibleTo(p) || !p.hasLineOfSight(mob)) continue;
            nearest=d;
            eyes=mob.getEyePosition();
        }
        if (eyes==null) return;
        if (lastShooter==null) System.out.println("TAS_OPEN_SIGHT elapsed="+(now-start)+" stage="+stage
                +" at="+p.blockPosition()+" shooter="+BlockPos.containing(eyes)+" range="+Math.sqrt(nearest));
        lastShooter=BlockPos.containing(eyes);
        forgetShooter=now+400;
        if (nearest<24*24 && withdraw(mc,eyes)) return;
        double limit=avoidance(p.blockPosition(),lastShooter);
        if (action==0 && route.stream().anyMatch(step->step.distSqr(lastShooter)<limit)) {
            System.out.println("TAS_OPEN_DETOUR elapsed="+(now-start)+" stage="+stage+" shooter="+lastShooter);
            route.clear();
            target=null;
            actionReset();
        }
    }

    private static double avoidance(BlockPos source, BlockPos shooter) {
        int radius=watchForCover() ? 28 : 16;
        return Math.min(radius*radius,source.distSqr(shooter));
    }

    // Remember only a firing position actually seen from the client.
    private static BlockPos watchBank(Minecraft mc) {
        if (watchForCover()) return lastShooter;
        if (RUIN || !(stage==Stage.WATER || stage==Stage.FIBER || stage==Stage.TIMBER || stage==Stage.SUPPLY))
            return null;
        var p=mc.player;
        long now=mc.level.getGameTime();
        if (now>=forgetShooter) lastShooter=null;
        if (now<nextLook) return lastShooter;
        nextLook=now+10;
        double nearest=24*24;
        for (var mob:mc.level.getEntitiesOfClass(Monster.class,p.getBoundingBox().inflate(24),
                m->m instanceof RangedAttackMob && m.isAlive())) {
            double d=p.distanceToSqr(mob);
            if (d>=nearest || !p.hasLineOfSight(mob)) continue;
            nearest=d;
            lastShooter=mob.blockPosition().immutable();
            forgetShooter=now+200;
        }
        if (lastShooter!=null && !route.isEmpty() && p.onGround() && target!=null && action==0) {
            double limit=avoidance(p.blockPosition(),lastShooter);
            if (route.stream().anyMatch(step->step.distSqr(lastShooter)<limit)) {
                System.out.println("TAS_OPEN_DETOUR elapsed="+(now-start)+" stage="+stage+" shooter="+lastShooter);
                route.clear();
                target=null;
                actionReset();
            }
        }
        return lastShooter;
    }

    // A one-block descent needs room to stop. If a single extra stride would
    // carry us over a damaging drop, approach the shelf from a different side.
    private static boolean cliffAhead(Level level, BlockPos landing, Direction heading) {
        var beyond=landing.relative(heading);
        if (!level.isLoaded(beyond)) return true;
        for (int depth=0;depth<=4;depth++)
            if (!clear(level,beyond.below(depth))) return false;
        return true;
    }

    private static BlockPos walkingStep(Level level, BlockPos here, Direction dir) {
        var next=here.relative(dir);
        if (!level.isLoaded(next)) return null;
        if (stage==Stage.HUNT && HuntingOpening.impassable(here,next)) return null;
        if (!stand(level,next)) {
            if (clear(level,here.above(2)) && stand(level,next.above())) next=next.above();
            else if (clear(level,next.above()) && stand(level,next.below())
                    && !cliffAhead(level,next.below(),dir)) next=next.below();
            else return null;
        }
        if (!blockedCrossings.isEmpty() && blockedCrossings.contains(new Crossing(here,next))) return null;
        return RUIN && ExploringOpening.impassable(here,next) ? null : next;
    }

    // A slip does not make a distant bank disappear. Rejoin the known footpath locally,
    // keeping the ordinary movement, danger, loading and drinking checks.
    private static boolean rejoinBank(Level level, BlockPos source, BlockPos danger) {
        if (bankRetries>=2 || route.size()<5 || target==null || !target.equals(drinkingHole)) return false;
        bankRetries++;
        double limit=danger==null ? 0 : avoidance(source,danger);
        var queue=new ArrayDeque<BlockPos>();
        var prev=new HashMap<BlockPos,BlockPos>();
        queue.add(source);
        prev.put(source,null);
        while (!queue.isEmpty() && prev.size()<512) {
            var here=queue.removeFirst();
            if (route.contains(here)) {
                while (!route.getFirst().equals(here)) route.removeFirst();
                for (var pos=prev.get(here);pos!=null;pos=prev.get(pos)) route.addFirst(pos);
                lastStep=null;
                actionReset();
                System.out.println("TAS_OPEN_REJOIN target="+target+" via="+here+" from="+source+" retry="+bankRetries);
                return true;
            }
            for (var dir:DIRS) {
                var next=walkingStep(level,here,dir);
                if (next==null || prev.containsKey(next) || danger!=null && next.distSqr(danger)<limit) continue;
                if (SURFACE_WATER && !level.canSeeSky(next.above())) continue;
                prev.put(next,here);
                queue.addLast(next);
            }
        }
        return false;
    }

    private static BlockPos find(Level level, BlockPos source, boolean stone, boolean wood, BlockPos danger) {
        return find(level,source,stone,wood,danger,SURFACE_WATER && stage==Stage.WATER);
    }

    private static BlockPos find(Level level, BlockPos source, boolean stone, boolean wood, BlockPos danger, boolean outside) {
        clearing=false;
        lastStep=null;
        double limit=danger==null ? 0 : avoidance(source,danger);
        var queue = new ArrayDeque<BlockPos>();
        var prev = new HashMap<BlockPos,BlockPos>();
        var hops=new HashMap<BlockPos,Integer>();
        // Prefer a short detour toward a barrel we have actually seen rather
        // than carrying the first tool materials back from the opposite slope.
        var aim=RUIN && stage==Stage.FORAGE ? ExploringOpening.forageAim(source) : null;
        boolean track=stage==Stage.HUNT || stage==Stage.RUIN || aim!=null;
        BlockPos pickup=null;
        double cost=Double.POSITIVE_INFINITY;
        if (track) hops.put(source,0);
        queue.add(source);
        prev.put(source,null);
        BlockPos scout = null;
        double best = Double.NEGATIVE_INFINITY;
        scouting = false;
        while (!queue.isEmpty() && prev.size() < 12500) {
            var here = queue.removeFirst();
            if (stage==Stage.COOL && here.distManhattan(source)>30) continue;
            var found = nearby(level,here,stone,wood);
            if (found != null && (!outside || level.canSeeSky(here.above()))) {
                if (aim==null || hops.get(here)<=3) {
                    for (var pos = here; pos != null; pos = prev.get(pos)) route.addFirst(pos);
                    return found;
                }
                double candidate=hops.get(here)+1.5*Math.sqrt(aim.distSqr(here))+Math.abs(here.getY()-source.getY());
                if (candidate<cost) { cost=candidate; pickup=here; }
            }
            if (pickup!=null && hops.get(here)>=24) break;
            // Only inspect loaded ground. If no goal is nearby, actually walk out
            // toward an unexplored low spot to bring another stretch into view.
            if (stage == Stage.HUNT || stage == Stage.RUIN) {
                double score=stage==Stage.HUNT ? HuntingOpening.score(level,here,source,hops.get(here))
                        : ExploringOpening.score(level,here,source,hops.get(here));
                if (score>best) { best=score; scout=here; }
            } else if (stage == Stage.MINE_SITE) {
                double score=MiningOpening.siteScore(level,here,source);
                if (score>best) { best=score; scout=here; }
            } else if (here.distManhattan(source)==42 && surveyed.size()<10) {
                double score = source.distSqr(here);
                for (var old : surveyed) score = Math.min(score,old.distSqr(here));
                if (stage == Stage.WATER) score -= 50*Math.abs(63-here.getY());
                if (score>best) { best=score; scout=here; }
            }
            for (var dir : DIRS) {
                var next=walkingStep(level,here,dir);
                if (next==null) continue;
                if (danger!=null && next.distSqr(danger)<limit) continue;
                // Try walking to an open bank before descending under a cave roof.
                if (outside && !level.canSeeSky(next.above())) continue;
                if (!prev.containsKey(next)) {
                    prev.put(next,here);
                    if (track) hops.put(next,hops.get(here)+1);
                    queue.addLast(next);
                }
            }
        }
        if (pickup!=null) {
            for (var pos=pickup;pos!=null;pos=prev.get(pos)) route.addFirst(pos);
            return pickup;
        }
        if (outside && scout==null) return find(level,source,stone,wood,danger,false);
        if (danger!=null && scout==null) {
            // A narrow shore may have just one exit. Do not keep cancelling the
            // fallback walk while a stale sighting still covers it.
            nextLook=level.getGameTime()+(stage==Stage.FORAGE ? 4 : 80);
            lastShooter=null;
            System.out.println("TAS_OPEN_NARROW_EXIT elapsed="+(level.getGameTime()-start)+" stage="+stage);
            return find(level,source,stone,wood,null);
        }
        if (stage==Stage.COOL) return null;
        if (stage==Stage.SHOVEL) throw new IllegalStateException("cannot return to assembly table "+table+" from "+source);
        if ((stage==Stage.BED || stage==Stage.SET_BED || stage==Stage.DEPOT) && scout==null && obstructions<6) {
            var possible=new ArrayList<BlockPos>();
            possible.add(source.above(2));
            for (var side : DIRS) {
                var near=source.relative(side);
                possible.add(near.above());
                possible.add(near);
            }
            for (var at : possible) {
                if (!level.isLoaded(at) || missed.contains(at)) continue;
                var block=level.getBlockState(at);
                if (!block.is(BlockTags.LEAVES) && !block.is(BlockTags.LOGS_THAT_BURN)) continue;
                clearing=true;
                obstructions++;
                System.out.println("TAS_OPEN_CLEAR_EXIT pos="+at+" state="+block+" attempts="+obstructions);
                return at;
            }
        }
        if (scout != null) {
            surveyed.add(source);
            scouting = stage != Stage.MINE_SITE && stage != Stage.HUNT && stage != Stage.RUIN;
            for (var pos=scout;pos!=null;pos=prev.get(pos)) route.addFirst(pos);
            return scout;
        }
        throw new IllegalStateException("TAS_CHECK_FAIL no reachable goal " + stage + " at " + source +
            " stone="+stone+" wood="+wood+" surveyed="+surveyed);
    }

    static void submit(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        task = server.submit(() -> OpeningMetrics.measure(server.getPlayerList().getPlayer(id),action));
    }

    private static void goal(Minecraft mc, Stage next, Consumer<ServerPlayer> action) {
        var current = stage;
        submit(mc,p -> {
            action.accept(p);
            report(p,current);
            stage = next;
        });
        surveyed.clear();
        blockedCrossings.clear();
        target = null;
        actionReset();
        wait = 8;
    }

    private static void actionReset() {
        action = progress = 0;
        sipping = false;
    }

    // Reserve three harvested plant fibres for emergency field care.
    // Craft it separately so the normal post-pick supply and cost stay visible.
    private static void makeSpare(ServerPlayer p) {
        if (died || !p.isAlive()) return;
        var fiber=Materials.PLANT_FIBER.get();
        var inv=p.getInventory();
        int before=inv.countItem(fiber);
        int rolls=inv.countItem(Trauma.BANDAGE.get());
        expect(p.gameMode.getGameModeForPlayer().isSurvival() && p.containerMenu==p.inventoryMenu
                && before>=3 && rolls==0,"early dressing prerequisites");
        craft(p,fiber,fiber,fiber);
        p.inventoryMenu.broadcastChanges();
        expect(inv.countItem(fiber)==before-3 && inv.countItem(Trauma.BANDAGE.get())==1,
                "early dressing recipe or cost");
        spareMade=true;
        report(p,"EARLY_BANDAGE");
    }

    private static boolean needsAid(Player p) {
        if (Care.find(p)<0 || p.isShiftKeyDown() || p.isUsingItem() || p.containerMenu!=p.inventoryMenu
                || !p.inventoryMenu.getCarried().isEmpty() || p.getCooldowns().isOnCooldown(Trauma.BANDAGE.get()))
            return false;
        for (int part=0;part<Trauma.count();part++)
            if (Trauma.severe(part,Trauma.hp(p,part)) && Care.canTreat(p,part)) return true;
        return false;
    }

    // Keep the original slot equipped until the normal server use action completes or is interrupted.
    // Never interrupt an active sip or the start/stop pair of a surface harvest.
    private static boolean firstAid(Minecraft mc) {
        var p=mc.player;
        long now=mc.level.getGameTime();
        if (now<nextAid || !p.onGround() || p.isInWater() || sipping || target!=null && action>0
                || stage==Stage.FINISH || !needsAid(p)) return false;
        nextAid=now+10; // Wait for the inventory/vitals sync before considering a retry.
        if (stage==Stage.MINING) MiningOpening.interrupt(mc);
        if (stage==Stage.HUNT) HuntingOpening.interrupt(mc);
        submit(mc,OpeningCheck::dress);
        return true;
    }

    static void dress(ServerPlayer p) {
        if (died || !p.isAlive() || !p.gameMode.getGameModeForPlayer().isSurvival() || !needsAid(p)) return;
        var inv=p.getInventory();
        int source=Care.find(p);
        var hand=source==Inventory.SLOT_OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        int selected=inv.selected;
        boolean swap=hand==InteractionHand.MAIN_HAND && source!=selected;
        int menuSlot=source<9 ? source+36 : source;
        var bandage=Trauma.BANDAGE.get();
        int before=inv.getItem(source).getCount();
        var original=p.getMainHandItem().copy();
        int[] doses=new int[Trauma.count()];
        for (int part=0;part<doses.length;part++) doses[part]=Care.remaining(p,part);
        if (swap) p.inventoryMenu.clicked(menuSlot,selected,ClickType.SWAP,p);
        expect(p.getItemInHand(hand).is(bandage),"bandage not in hand");
        p.gameMode.useItem(p,p.level(),p.getItemInHand(hand),hand);
        expect(p.isUsingItem() && p.getUseItemRemainingTicks()==32 && p.getItemInHand(hand).getCount()==before,
                "missing bandage charge");
        p.inventoryMenu.broadcastChanges();
        finishAid=user->{
            expect(user==p,"aid crossed sessions");
            if (swap) p.inventoryMenu.clicked(menuSlot,selected,ClickType.SWAP,p);
            p.inventoryMenu.broadcastChanges();
            expect(inv.selected==selected && p.inventoryMenu.getCarried().isEmpty()
                    && (source==selected || ItemStack.matches(p.getMainHandItem(),original)),"bandage slot restore");
            var rest=inv.getItem(source);
            expect(rest.isEmpty() || rest.is(bandage),"bandage displaced");
            int treated=-1;
            for (int part=0;part<doses.length;part++) if (Care.remaining(p,part)>doses[part]) {
                expect(treated<0 && doses[part]==0,"more than one course from a single bandage");
                treated=part;
            }
            if (treated<0) {
                expect(rest.getCount()==before,"bandage spent without starting a course");
                System.out.println("TAS_OPEN_AID_RETRY elapsed="+(p.level().getGameTime()-start));
                return;
            }
            expect(rest.getCount()==before-1 && Milestone.TREAT.done(p),"bandage cost or treatment milestone");
            System.out.println("TAS_OPEN_AID elapsed="+(p.level().getGameTime()-start)+" stage="+stage
                    +" part="+treated+" hp="+Trauma.hp(p,treated)+" pending="+Care.remaining(p,treated)
                    +" slot="+source+" count="+before+"->"+rest.getCount());
            report(p,"FIRST_AID");
        };
    }

    // The disposable server may immediately respawn a dead player. Keep the
    // first injury and death timestamps even between client polling ticks.
    private static void observe(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || died) return;
        OpeningMetrics.travel(p);
        if ((stage==Stage.WATER || stage==Stage.MELT) && PlayerState.vitals(p).getLong("nextSip")>Math.max(start,sipBefore)
                && Milestone.WATER.done(p)) OpeningMetrics.drank(p,firstSevere);
        if (HUNT && stage==Stage.HUNT && HuntingOpening.ready(p)) OpeningMetrics.hunted(p,firstSevere);
        if (MINE && p.tickCount%3==0) {
            temperature=PlayerState.vitals(p).getFloat("temperature");
            int closest = -1;
            double distance = 25;
            for (var mob : p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(5),
                    m -> m.isAlive() && m.getTarget()==p)) {
                double d = p.distanceToSqr(mob);
                if (d<distance && p.hasLineOfSight(mob)) {
                    distance=d;
                    closest=mob.getId();
                }
            }
            threat=closest;
        }
        if (firstSevere < 0) {
            for (int i=0;i<Trauma.count();i++) {
                float hp=Trauma.hp(p,i);
                if (!Trauma.severe(i,hp)) continue;
                firstSevere=p.level().getGameTime()-start;
                OpeningMetrics.checkpoint(p,"severe",firstSevere);
                System.out.println("TAS_OPEN_SEVERE elapsed="+firstSevere+" part="+i+" hp="+hp+" pos="+p.blockPosition());
                break;
            }
        }
        if (!p.isAlive()) {
            died=true;
            OpeningMetrics.checkpoint(p,"death",firstSevere);
            System.out.println("TAS_OPEN_DEATH elapsed="+(p.level().getGameTime()-start)+" pos="+p.blockPosition()
                    +" cause="+p.getLastDamageSource());
        }
    }

    private static void report(ServerPlayer p, Stage phase) {
        report(p,phase.name());
    }

    static void report(ServerPlayer p, String phase) {
        OpeningMetrics.checkpoint(p,phase,firstSevere);
        var at=p.blockPosition();
        var inv=p.getInventory();
        var vitals=PlayerState.vitals(p);
        System.out.println("TAS_OPEN_STAGE "+phase+" elapsed="+(p.level().getGameTime()-start)+" distance="+Math.round(distance)
                +" pos="+at.toShortString()+" biome="+p.level().getBiome(at).unwrapKey().orElseThrow().location()
                +" season="+Climate.season(p.level(),at)+" temperature="+vitals.getFloat("temperature")
                +" water="+Survival.water(p)+" food="+p.getFoodData().getFoodLevel()
                +" severeSince="+firstSevere+" parasites="+vitals.getInt("parasites")+" thirst="+vitals.getInt("thirst")
                +" stone="+inv.countItem(Materials.STONE_BLANK.get())+" sticks="+inv.countItem(Items.STICK)
                +" fiber="+inv.countItem(Materials.PLANT_FIBER.get())+" bandage="+inv.countItem(Trauma.BANDAGE.get())
                +" timber="+inv.items.stream().filter(s->s.is(ItemTags.LOGS_THAT_BURN)).mapToInt(ItemStack::getCount).sum());
    }

    static boolean tick(Minecraft mc) {
        if (failure!=null) {
            if (!task.isDone()) return false;
            task.join();
            throw failure;
        }
        try {
            return advance(mc);
        } catch (RuntimeException e) {
            System.out.println("TAS_OPEN_FAILED stage="+stage+" elapsed="+(mc.level.getGameTime()-start)
                    +" pos="+mc.player.position()+" distance="+Math.round(distance)+" food="+mc.player.getFoodData().getFoodLevel()
                    +" biome="+mc.level.getBiome(mc.player.blockPosition()).unwrapKey().orElseThrow().location()
                    +" target="+target+" next="+route.peek()+" action="+action
                    +(MINE ? " "+MiningOpening.state() : "")+" error="+e);
            if (!OpeningMetrics.SAMPLE) throw e;
            failure=e;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            task=server.submit(() -> OpeningMetrics.failed(server.getPlayerList().getPlayer(id),stage.name(),e.toString(),firstSevere));
            return false;
        }
    }

    static void pickupFixture(Minecraft mc) {
        expect(Boolean.getBoolean("tas.torPickup") && HUNT && !started, "unexpected pickup fixture");
        started=true;
        wait=0;
        start=mc.level.getGameTime();
        stage=Stage.HUNT;
        HuntingOpening.oneShellFixture(mc);
    }

    private static boolean advance(Minecraft mc) {
        var player = mc.player;
        mc.options.keyUp.setDown(false);
        if (MINE) {
            mc.options.keyDown.setDown(false);
            mc.options.keyLeft.setDown(false);
            mc.options.keyRight.setDown(false);
        }
        mc.options.keyJump.setDown(MINE && player.isUnderWater());
        mc.options.keyUse.setDown(finishAid!=null && player.isUsingItem() && player.getUseItem().is(Trauma.BANDAGE.get()));
        mc.options.keyShift.setDown(OpeningMetrics.SAMPLE && stage==Stage.WATER && target!=null
                && route.isEmpty() && !scouting && player.onGround() && !player.isInWater());
        if (task != null) {
            if (!task.isDone()) return false;
            task.join();
            task = null;
        }
        if (finishAid!=null && !died && player.isAlive()) {
            submit(mc,p->{
                if (p.isUsingItem()) return;
                var finish=finishAid;
                finishAid=null;
                finish.accept(p);
            });
            return false;
        }
        if (started && !died && player.isAlive() && watchForCover()) watchShooter(mc);
        if (MINE && started && !died && player.isAlive() && defend(mc)) return false;
        if (CAUTIOUS && started && !died && player.isAlive() && firstAid(mc)) return false;
        if (wait-- > 0) return false;
        var inv=player.getInventory();
        if (!started) {
            started=true;
            expect(inv.isEmpty() && mc.gameMode.getPlayerMode().isSurvival(), "not empty-handed");
            // Start the same clock used for every checkpoint, after client loading and settling.
            submit(mc,p->{
                start=p.level().getGameTime();
                OpeningMetrics.start(p,start,RUIN ? "exploration" : HUNT ? "hunting" : MINE ? "mining" : "camp");
                if (CAUTIOUS) System.out.println("TAS_OPEN_STRATEGY cautious");
                if (MELT) {
                    expect(GUARDED_FORAGE && OpeningMetrics.SAMPLE,"melt requires a cautious mining sample");
                    System.out.println("TAS_OPEN_STRATEGY wooden_shovel_campfire");
                }
                if (SURFACE_WATER) System.out.println("TAS_OPEN_STRATEGY prefer_open_bank");
                NeoForge.EVENT_BUS.addListener(OpeningCheck::observe);
                if (MINE) NeoForge.EVENT_BUS.addListener(OpeningCheck::damage);
                if (HUNT) HuntingOpening.listen(start);
            });
            return false;
        }
        expect(!died && !player.isDeadOrDying() && player.deathTime==0, "death during opening");
        expect(mc.level.getGameTime()-start<(HUNT || RUIN ? 30000 : MINE ? 15500 : 11000), "route timeout");
        ++ticks;
        if (previous != null) distance+=previous.distanceTo(player.position());
        previous=player.position();
        if (stage==Stage.MINING) return MiningOpening.tick(mc,start);
        if (stage==Stage.MELT) {
            aim(player,fire.getBottomCenter().add(0,.2,0));
            if (action==0) {
                submit(mc,MeltOpening::prepare);
                wait=5;
            } else if (action==1) {
                MeltOpening.drink(mc,fire);
                wait=6;
            } else {
                goal(mc,Stage.FIBER,p->{
                    MeltOpening.verify(p);
                    report(p,Stage.WATER);
                });
                return false;
            }
            action++;
            return false;
        }
        if (OpeningMetrics.SAMPLE && drinkingBank!=null && (stage==Stage.FIBER || stage==Stage.WATER)) {
            if (player.isInWater()) {
                // A one-block ice opening is narrower than the turn needed to climb out.
                // First swim back under the visible hole, then turn toward the intact bank.
                boolean under=player.getY()<drinkingBank.getY()-1.15 && water(mc.level,drinkingHole);
                var toward=under ? drinkingHole : drinkingBank;
                if (swimTicks++==0) System.out.println("TAS_OPEN_SWIM at="+player.position()+" bank="+drinkingBank+" hole="+drinkingHole);
                expect(swimTicks<160,"cannot swim from "+player.position()+" toward "+toward);
                var delta=toward.getBottomCenter().subtract(player.position()).multiply(1,0,1);
                var steer=delta.subtract(player.getDeltaMovement().multiply(2,0,2));
                aim(player,player.getEyePosition().add(steer));
                mc.options.keyUp.setDown(steer.horizontalDistance()>.12);
                mc.options.keyShift.setDown(false);
                mc.options.keyJump.setDown(true);
                return false;
            }
            if (stage==Stage.FIBER && player.onGround()) drinkingBank=null;
        }
        var danger=CAUTIOUS ? watchBank(mc) : null;
        if (HUNT && stage!=Stage.HUNT) HuntingOpening.observe(mc);
        if (RUIN) {
            ExploringOpening.observe(mc,start,stage==Stage.FORAGE);
            if (stage!=Stage.RUIN && player.onGround() && ExploringOpening.exposed(player.blockPosition(),route)) {
                System.out.println("TAS_RUIN_AVOID stage="+stage+" target="+target+" at="+player.blockPosition());
                route.clear();
                target=null;
                actionReset();
            }
        }
        if (stage==Stage.RUIN) {
            if (ExploringOpening.furnaceLit()) {
                route.clear();
                goal(mc,Stage.MINING,p->{});
                return false;
            }
            if (ExploringOpening.replan(target)) { route.clear(); target=null; progress=0; }
            if (ExploringOpening.busy(mc,temperature)) return false;
            if (target==null && player.onGround() && ExploringOpening.wantsFire(player,temperature)
                    && benchSite(mc.level,player.blockPosition(),null)!=null) {
                ExploringOpening.warming(mc);
                submit(mc,user->{
                    craftStage(user,Stage.FIRE,null);
                    report(user,"RUIN_FIRE");
                });
                return false;
            }
        }
        if (stage==Stage.HUNT) {
            if (!CAUTIOUS && HuntingOpening.firstAid(mc)) return false;
            if (HuntingOpening.provisioned(player)) {
                route.clear();
                goal(mc,Stage.MINING,MiningOpening::begin);
                return false;
            }
            if (HuntingOpening.replan(mc,target)) { route.clear(); target=null; progress=0; }
            if (HuntingOpening.busy(mc,temperature)) return false;
            if (target==null && player.onGround() && HuntingOpening.wantsFire(player,temperature)
                    && benchSite(mc.level,player.blockPosition(),null)!=null) {
                HuntingOpening.warming(mc);
                submit(mc,user->{
                    craftStage(user,Stage.FIRE,null);
                    report(user,"HUNT_FIRE");
                });
                return false;
            }
        }
        if (target==null) {
            // Breaking ice can carry us into the drinking hole. Swim all the
            // way to the solid block we just walked from, even with head above
            // water. Waiting for onGround here would leave us treading water.
            if (RUIN && drinkingBank!=null && (stage==Stage.FIBER || stage==Stage.WATER) && player.isInWater()) {
                if (progress++==0) System.out.println("TAS_RUIN_SWIM at="+player.position()+" bank="+drinkingBank);
                expect(progress<140,"cannot leave drinking hole "+drinkingBank+" at "+player.position());
                var delta=drinkingBank.getBottomCenter().subtract(player.position()).multiply(1,0,1);
                aim(player,player.getEyePosition().add(delta));
                mc.options.keyUp.setDown(delta.horizontalDistance()>.15);
                mc.options.keyJump.setDown(true);
                return false;
            }
            if (!player.onGround()) return false;
            boolean headingDown=stage==Stage.DEPOT || stage==Stage.MINE_SITE || stage==Stage.HUNT && HuntingOpening.roaming()
                    || stage==Stage.RUIN && ExploringOpening.roaming();
            // A working pick is useless with both arms disabled by heat.
            // Reserve a little more margin before walking to the mine entrance.
            if (MINE && rests<(HUNT || RUIN ? 7 : 4) && (stage==Stage.FIBER || stage==Stage.TIMBER || stage==Stage.SUPPLY || headingDown)
                    && temperature>=(headingDown ? 38.82F : 39.02F) && mc.level.getGameTime()>=nextRest) {
                resume=stage;
                stage=Stage.COOL;
                bank=null;
            }
            boolean stone=stage==Stage.FORAGE && inv.countItem(Materials.STONE_BLANK.get())<4;
            int fiber=inv.countItem(Materials.PLANT_FIBER.get());
            seekFiber=stage==Stage.FORAGE && fiber<(MELT ? 9 : 8) || stage==Stage.FIBER && fiber<24;
            boolean wood=stage==Stage.FORAGE && inv.countItem(Items.STICK)<7 || seekFiber;
            if (stage==Stage.SUPPLY && RUIN) {
                // Bring a table, a guard, a binding and enough fuel to use the ruin's furnace.
                // A cold camp also needs a second fire drill.
                boolean cold=temperature<35.9f;
                stone=inv.countItem(Materials.STONE_BLANK.get())<2;
                seekFiber=fiber<(cold ? 6 : 4);
                wood=seekFiber || inv.countItem(Items.STICK)<(cold ? 10 : 6);
            } else if (stage==Stage.SUPPLY) {
                // Seven of each cover both stations, two spare picks, the guard and the final binding.
                int required=7+MiningOpening.PATCHES;
                stone=inv.countItem(Materials.STONE_BLANK.get())<required;
                // In cold weather keep one extra fire drill's worth of fuel and bindings.
                boolean cold=HUNT && temperature<35.9f;
                // Four sticks for two tables and two picks, four for fuel and
                // one for the sword. A cold hunting trip reserves another fire.
                seekFiber=fiber<required+(cold ? 2 : 0);
                wood=seekFiber || inv.countItem(Items.STICK)<(cold ? 13 : 9);
            }
            switch (stage) {
                case SHOVEL_LOG -> {
                    if (inv.items.stream().filter(s->s.is(ItemTags.LOGS_THAT_BURN)).mapToInt(ItemStack::getCount).sum()>=2) {
                        goal(mc,Stage.SHOVEL,MeltOpening::prepareWood);
                        return false;
                    }
                }
                case SNOW -> {
                    if (inv.countItem(Items.SNOWBALL)>0 || inv.countItem(Items.SNOW_BLOCK)>0) {
                        goal(mc,Stage.FIRE,MeltOpening::stow);
                        return false;
                    }
                }
                case FORAGE -> {
                    if (GUARDED_FORAGE && !spareMade && fiber>=3 && Care.find(player)<0) {
                        submit(mc,OpeningCheck::makeSpare);
                        wait=8;
                        return false;
                    }
                    if (!stone && !wood) {
                        goal(mc,Stage.TABLE,p->expect(p.getInventory().countItem(Materials.PLANT_FIBER.get())>=8,"too little fiber"));
                        return false;
                    }
                }
                case FIBER -> {
                    if (!wood) {
                        goal(mc,Stage.TIMBER,OpeningCheck::weave);
                        return false;
                    }
                }
                case TIMBER -> {
                    if (inv.items.stream().filter(s->s.is(ItemTags.LOGS_THAT_BURN)).mapToInt(ItemStack::getCount).sum()>=(MINE && !RUIN ? 3 : 2)) {
                        goal(mc,Stage.BED,p->{});
                        return false;
                    }
                }
                case FINISH -> { return true; }
                case SUPPLY -> {
                    if (!stone && !wood) {
                        if (RUIN) goal(mc,Stage.RUIN,ExploringOpening::prepare);
                        else goal(mc,Stage.DEPOT,p -> {});
                        return false;
                    }
                }
                case TABLE,FIRE,WATER,BED,SET_BED,DEPOT,MINE_SITE,HUNT,RUIN,COOL,SHOVEL -> {}
                default -> {
                    var now=stage;
                    goal(mc,MELT && now==Stage.BANDAGE ? Stage.SHOVEL_LOG : Stage.values()[stage.ordinal()+1],p->craftStage(p,now,null));
                    return false;
                }
            }
            if (stage==Stage.HUNT) HuntingOpening.plan(mc);
            if (stage==Stage.RUIN) ExploringOpening.plan(mc);
            target=find(mc.level,player.blockPosition(),stone,wood,stage==Stage.COOL ? null : danger);
            if ((RUIN || OpeningMetrics.SAMPLE) && stage==Stage.WATER && !scouting && !route.isEmpty()) {
                drinkingBank=route.getLast();
                drinkingHole=target;
                swimTicks=0;
            }
            if (stage==Stage.COOL && target==null) {
                stage=resume;
                nextRest=mc.level.getGameTime()+160;
                System.out.println("TAS_OPEN_NO_SHADE pos="+player.blockPosition()+" temperature="+temperature);
                return false;
            }
            System.out.println("TAS_OPEN_ROUTE "+stage+" target="+target+" length="+route.size()+" scout="+scouting+" ticks="+ticks);
            actionReset();
        }
        if (!route.isEmpty()) {
            var step = route.getFirst();
            var delta = step.getBottomCenter().subtract(player.position());
            // A jump apex or an airborne turn is not a landing. Recheck the
            // next edge against the actual feet after a slip or knockback.
            boolean landed=player.onGround();
            boolean displaced=landed && (Math.abs(delta.y())>1.25 || delta.horizontalDistance()>1.8);
            boolean changed=lastStep!=null && (!mc.level.isLoaded(step) || !stand(mc.level,step));
            if (displaced || changed || progress>=55 && lastStep!=null) {
                System.out.println("TAS_OPEN_REPLAN stage="+stage+" at="+player.position()+" from="+lastStep
                        +" next="+step+" reason="+(displaced ? "displaced" : changed ? "terrain" : "stalled"));
                if (OpeningMetrics.SAMPLE && stage==Stage.WATER && !scouting && displaced && !changed
                        && rejoinBank(mc.level,player.blockPosition(),danger)) return false;
                if (lastStep!=null) {
                    if (!displaced && !changed && stage==Stage.HUNT) HuntingOpening.blocked(step);
                    else if (!displaced && !changed && stage==Stage.RUIN) ExploringOpening.blocked(step);
                    else expect(blockedCrossings.add(new Crossing(lastStep,step)) && blockedCrossings.size()<=16,
                            "repeated obstruction "+lastStep+" to "+step);
                }
                route.clear();
                target=null;
                actionReset();
                return false;
            }
            if (delta.horizontalDistance() < .31 && Math.abs(delta.y()) < .55 && landed) {
                lastStep=route.removeFirst();
                progress = 0;
            } else {
                expect(++progress < 75,"cannot walk from "+player.position()+" to "+step);
                // Counter drift during a descent before turning on a narrow ledge.
                var steering=!landed && lastStep!=null && step.getY()<lastStep.getY()
                        ? delta.subtract(player.getDeltaMovement().scale(4)) : delta;
                player.setYRot((float)Math.toDegrees(Math.atan2(-steering.x,steering.z)));
                player.setXRot(15);
                mc.options.keyUp.setDown(steering.horizontalDistance() > .13);
                mc.options.keyJump.setDown(delta.y() > .35 && player.onGround());
            }
            if (!route.isEmpty() || !player.onGround()) return false;
        }
        if (stage==Stage.HUNT || stage==Stage.RUIN) {
            if (stage==Stage.HUNT) HuntingOpening.arrive(mc,target);
            else ExploringOpening.arrive(mc);
            target=null;
            return false;
        }
        if (scouting) {
            target=null;
            wait=withdrawing ? 0 : 6;
            withdrawing=false;
            return false;
        }
        var pos=target;
        if (OpeningMetrics.SAMPLE && stage==Stage.WATER && drinkingBank!=null && action==0 && !sipping) {
            // Arrest ice drift before swinging the pick, rather than mining the block underfoot.
            if (!player.onGround()) return false;
            mc.options.keyShift.setDown(true);
            var delta=drinkingBank.getBottomCenter().subtract(player.position()).multiply(1,0,1);
            var drift=player.getDeltaMovement().multiply(1,0,1);
            if (delta.horizontalDistance()>.23 || drift.horizontalDistance()>.018) {
                expect(++progress<90,"cannot brake at drinking bank "+drinkingBank);
                var steer=delta.subtract(drift.scale(4));
                aim(player,player.getEyePosition().add(steer));
                mc.options.keyUp.setDown(steer.horizontalDistance()>.12);
                return false;
            }
        }
        if (clearing) {
            dig(mc,pos);
            return false;
        }
        if (stage==Stage.TABLE || stage==Stage.FIRE) {
            if (!player.onGround()) return false;
            if (!player.blockPosition().equals(pos) || !campSite(mc.level,pos)) {
                target=null;
                return false;
            }
            // The route's .31 arrival tolerance lets a .6-wide player overlap
            // the adjacent block. Brake, then take short steps into the centre.
            var offset=pos.getBottomCenter().subtract(player.position()).multiply(1,0,1);
            if (player.getDeltaMovement().horizontalDistance()>.02 || offset.horizontalDistance()>.15) {
                expect(++progress<75,"cannot settle at camp "+pos);
                if (progress==1) System.out.println("TAS_OPEN_ALIGN stage="+stage+" pos="+player.position()+" site="+pos);
                if (player.getDeltaMovement().horizontalDistance()<=.02) {
                    aim(player,player.getEyePosition().add(offset));
                    mc.options.keyUp.setDown(true);
                }
                return false;
            }
            var now=stage;
            goal(mc,now==Stage.TABLE ? Stage.AXE : MELT ? Stage.MELT : Stage.WATER,p->craftStage(p,now,null));
            return false;
        }
        if (stage==Stage.BED || stage==Stage.DEPOT || stage==Stage.SHOVEL) {
            aim(player,pos.getBottomCenter());
            if (++action<5) return false;
            if (player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(pos))) {
                aim(player,player.blockPosition().getCenter());
                mc.options.keyUp.setDown(true);
                wait=3;
                target=null;
                return false;
            }
            if (stage==Stage.SHOVEL) goal(mc,Stage.SNOW,p->MeltOpening.assemble(p,table,pos));
            else if (stage==Stage.DEPOT) goal(mc,HUNT ? Stage.HUNT : Stage.MINE_SITE,MiningOpening::prepare);
            else goal(mc,Stage.SET_BED,p->craftStage(p,Stage.BED,pos));
            return false;
        }
        if (stage==Stage.COOL) {
            cool(mc,pos);
            return false;
        }
        if (stage==Stage.MINE_SITE) {
            goal(mc,Stage.MINING,MiningOpening::begin);
            return false;
        }
        if (stage==Stage.SET_BED) {
            var dir=Direction.getNearest(pos.getX()-player.getBlockX(),0,pos.getZ()-player.getBlockZ());
            player.setYRot(dir.toYRot());
            player.setXRot(55);
            if (++action<6) return false;
            if (player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(pos))) {
                target=null;
                return false;
            }
            goal(mc,MINE ? Stage.SUPPLY : Stage.FINISH,p->{
                select(p,s->s.is(Items.WHITE_BED));
                use(p,pos.below());
                expect(p.level().getBlockState(pos).is(Blocks.WHITE_BED) &&
                        p.level().getBlockState(pos.relative(dir)).is(Blocks.WHITE_BED),"bed placement "+pos+" facing="+p.getDirection());
                for (var node : new Milestone[]{Milestone.STONE,Milestone.FIBER,Milestone.TABLE,Milestone.AXE,
                        Milestone.PICK,Milestone.WOOD,Milestone.BANDAGE,Milestone.FIRE,Milestone.WATER,Milestone.BED})
                    expect(node.done(p),"missing natural opening milestone "+node+" flags="+Milestone.bits(p));
                System.out.println("TAS_GUIDE_FIELD flags="+Milestone.bits(p)+" essentials=10 noGuideOpened=true");
                System.out.println((MINE ? "TAS_OPEN_BED" : "TAS_OPEN_OK")+" table="+table+" axe pick bandage campfire="+fire+" bed="+pos+" water="+Survival.water(p)
                        +" traveled="+Math.round(distance)+" blocks ticks="+(p.level().getGameTime()-start));
            });
            return false;
        }
        if (stage==Stage.WATER && water(mc.level,pos)) {
            aim(player,pos.getCenter());
            if (!sipping) {
                sipping=true;
                action=0;
                submit(mc,p->{
                    select(p,ItemStack::isEmpty);
                    waterBefore=Survival.water(p);
                    sipBefore=PlayerState.vitals(p).getLong("nextSip");
                });
                return false;
            }
            mc.options.keyShift.setDown(true);
            if (++action==6) mc.options.keyUse.setDown(true);
            if (action>=14) {
                mc.options.keyShift.setDown(false);
                submit(mc,p->{
                    if (PlayerState.vitals(p).getLong("nextSip") > Math.max(start,sipBefore)) {
                        expect(Milestone.WATER.done(p),"sip did not register");
                        expect(Survival.water(p)>waterBefore || Survival.water(p)>=19.9f,"sip did not replenish water");
                        report(p,Stage.WATER);
                        stage=Stage.FIBER;
                        surveyed.clear();
                    } else {
                        missed.add(pos);
                        System.out.println("TAS_OPEN_MISSED_WATER "+pos);
                        expect(missed.size()<8,"unable to drink");
                    }
                });
                target=null; wait=5;
            }
            return false;
        }
        dig(mc,pos);
        return false;
    }
    private static void cool(Minecraft mc, BlockPos pos) {
        var p=mc.player;
        if (bank==null) {
            bank=p.blockPosition();
            leavingWater=false;
            rests++;
            restStart=mc.level.getGameTime();
            submit(mc,user -> report(user,water(user.level(),pos) ? "WADE" : "SHADE"));
            wait=5; // Settle on shore before taking the single step into water.
            return;
        }
        long elapsed=mc.level.getGameTime()-restStart;
        boolean pool=water(mc.level,pos);
        // Water contact alone does not mean the player stopped on the shelf.
        // Brake against remaining momentum, swim up immediately after any slip
        // and commit to the bank if the shelf cannot be recovered quickly.
        if (temperature<=(pool ? 38.05F : 38.24F) || elapsed>1550 || p.getAirSupply()<p.getMaxAirSupply()-20
                || !pool && p.isInWater()) leavingWater=true;
        if (leavingWater && !p.isInWater() && p.onGround() && p.blockPosition().equals(bank)) {
            goal(mc,resume,user -> {});
            nextRest=mc.level.getGameTime()+300;
            return;
        }
        expect(elapsed<1700,"cannot leave cooling spot "+pos);
        if (pool || leavingWater || !p.blockPosition().equals(pos)) {
            var destination=(leavingWater ? bank : pos).getBottomCenter();
            var delta=destination.subtract(p.position()).multiply(1,0,1);
            double coast=p.isInWater() ? 3 : 1.5;
            var drift=p.getDeltaMovement().multiply(coast,0,coast);
            var correction=delta.subtract(drift);
            if (correction.horizontalDistance()>.19) {
                aim(p,p.getEyePosition().add(correction));
                mc.options.keyUp.setDown(true);
            }
            if (p.isUnderWater() || p.isInWater() && (leavingWater || p.getY()<pos.getY()-.05)
                    || p.onGround() && destination.y>p.getY()+.35)
                mc.options.keyJump.setDown(true);
        }
    }

    private static boolean axe(ItemStack stack) {
        return !stack.isEmpty() && !Equipment.broken(stack) && Equipment.skills(stack).contains("gathering");
    }

    private static void damage(LivingDamageEvent.Post event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer p)
                || !(event.getEntity() instanceof Mob mob)) return;
        System.out.println("TAS_OPEN_HIT elapsed="+(p.level().getGameTime()-start)+" target="+mob.getId()
                +" damage="+event.getNewDamage()+" hp="+mob.getHealth());
    }

    // Check the swept footprint, including inside corners on diagonal steps.
    // A single safe endpoint says nothing about the terrain between the two.
    private static boolean corridor(Minecraft mc, Vec3 direction) {
        var p=mc.player;
        var level=mc.level;
        double radius=p.getBbWidth()*.5;
        if (!p.onGround() || p.isInWater() || direction.horizontalDistanceSqr()<.99) return false;
        for (int i=1;i<=8;i++) {
            var step=direction.scale(i*.25);
            var foot=p.position().add(step);
            if (!level.noCollision(p,p.getBoundingBox().move(step))) return false;
            for (int x=-1;x<=1;x+=2) for (int z=-1;z<=1;z+=2) {
                var cell=BlockPos.containing(foot.x+x*radius,foot.y,foot.z+z*radius);
                if (!level.isLoaded(cell) || !stand(level,cell)) return false;
            }
        }
        return true;
    }

    private static void evade(Minecraft mc, Mob mob, boolean inReach) {
        var p=mc.player;
        boolean ranged=mob instanceof RangedAttackMob;
        if (!ranged && p.distanceToSqr(mob)>9) return;
        if (ranged && !inReach && approach!=null && stride>0 && stand(mc.level,approach)
                && approach.getBottomCenter().subtract(p.position()).horizontalDistance()>.23) {
            closeGap(mc);
            return;
        }
        approach=null;
        var toward=mob.position().subtract(p.position()).multiply(1,0,1).normalize();
        var left=new Vec3(toward.z,0,-toward.x);
        // Close on an archer while strafing. Back away from melee attacks
        // during the axe cooldown, keeping the crosshair on the attacker.
        int longitudinal=ranged && !inReach ? 1 : ranged ? 0 : -1;
        int preferred=(fightTicks/14)%2==0 ? 1 : -1;
        for (int side : new int[]{preferred,-preferred,0}) {
            var step=toward.scale(longitudinal).add(left.scale(side)).normalize();
            if (!corridor(mc,step)) continue;
            mc.options.keyUp.setDown(longitudinal>0);
            mc.options.keyDown.setDown(longitudinal<0);
            mc.options.keyLeft.setDown(side>0);
            mc.options.keyRight.setDown(side<0);
            return;
        }
        // No safe diagonal or straight retreat. Try either lateral escape.
        if (corridor(mc,left)) mc.options.keyLeft.setDown(true);
        else if (corridor(mc,left.reverse())) mc.options.keyRight.setDown(true);
        else if (ranged && !inReach) {
            // A narrow bank often leaves just one forward jump. Use the same
            // one-block step limits as the walking search, never a blind drop.
            var here=p.blockPosition();
            double best=-.01;
            for (var dir : DIRS) {
                double progress=toward.x*dir.getStepX()+toward.z*dir.getStepZ();
                if (progress<=best) continue;
                var at=here.relative(dir);
                if (!mc.level.isLoaded(at)) continue;
                if (!stand(mc.level,at)) {
                    if (clear(mc.level,here.above(2)) && stand(mc.level,at.above())) at=at.above();
                    else if (clear(mc.level,at.above()) && stand(mc.level,at.below())) at=at.below();
                    else continue;
                }
                approach=at;
                best=progress;
            }
            if (approach!=null) {
                stride=9;
                closeGap(mc);
            }
        }
    }

    private static void closeGap(Minecraft mc) {
        stride--;
        aim(mc.player,approach.getBottomCenter().add(0,1,0));
        mc.options.keyUp.setDown(true);
        if (mc.player.isInWater() || mc.player.onGround() && approach.getY()>mc.player.getY()+.35)
            mc.options.keyJump.setDown(true);
    }

    // A nearby attacker can interrupt a long harvest. Keep the normal weapon
    // cooldown and reach, and only step backwards onto known walkable ground.
    private static boolean defend(Minecraft mc) {
        var p=mc.player;
        var enemy=mc.level.getEntity(threat);
        if (!(enemy instanceof Mob mob) || !mob.isAlive() || !p.hasLineOfSight(mob) || p.distanceToSqr(mob)>25) {
            if (fighting!=-1) {
                System.out.println("TAS_OPEN_CLEAR elapsed="+(mc.level.getGameTime()-start)+" fightTicks="+fightTicks);
                fighting=-1;
                fightTicks=0;
                wait=5;
            }
            return false;
        }
        if (withdrawing && mob instanceof RangedAttackMob) return false;
        if (fighting!=mob.getId()) {
            fighting=mob.getId();
            approach=null;
            System.out.println("TAS_OPEN_THREAT elapsed="+(mc.level.getGameTime()-start)+" stage="+stage+
                    " mob="+BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType())+" id="+mob.getId()+" pos="+mob.blockPosition());
            if (stage==Stage.MINING) MiningOpening.interrupt(mc);
            if (HUNT && stage==Stage.HUNT) HuntingOpening.interrupt(mc);
            if (target!=null && action>=2 && route.isEmpty() && !sipping && !mc.level.isEmptyBlock(target))
                p.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                        ABORT_DESTROY_BLOCK,target,Direction.UP));
            target=null;
            if (stage==Stage.COOL) {
                stage=resume;
                nextRest=mc.level.getGameTime()+100;
            }
            route.clear();
            actionReset();
        }
        expect(++fightTicks<400,"could not clear attacker "+mob);
        aim(p,mob.getBoundingBox().getCenter());
        // An axe swing needs 0.35 blocks more clearance than a standard attack.
        boolean shorter=(HUNT || RUIN || OpeningMetrics.SAMPLE) && !(mob instanceof dev.theancientsouls.ecology.RockBeast) && axe(p.getMainHandItem());
        boolean inReach=p.canInteractWithEntity(mob,shorter ? -.4 : 0);
        evade(mc,mob,inReach);
        if (HUNT && mob instanceof dev.theancientsouls.ecology.RockBeast) {
            HuntingOpening.fight(mc,mob,inReach,OpeningCheck::axe);
            return true;
        }
        boolean quarry=OpeningMetrics.SAMPLE && (mob instanceof dev.theancientsouls.ecology.RockBeast
                || mob instanceof dev.theancientsouls.ecology.Veinborer)
                && p.getInventory().items.stream().anyMatch(MiningOpening::pick);
        if (quarry && !MiningOpening.pick(p.getMainHandItem())) {
            submit(mc,user -> select(user,MiningOpening::pick));
            return true;
        }
        if (!quarry && !axe(p.getMainHandItem()) && p.getInventory().items.stream().anyMatch(OpeningCheck::axe)) {
            submit(mc,user -> select(user,OpeningCheck::axe));
            return true;
        }
        if (inReach && p.getAttackStrengthScale(.5F)>=.95F) {
            System.out.println("TAS_OPEN_SWING elapsed="+(mc.level.getGameTime()-start)+" target="+mob.getId()
                    +" range="+p.distanceTo(mob)+" weapon="+p.getMainHandItem().getItem()
                    +" charge="+p.getAttackStrengthScale(.5F));
            mc.gameMode.attack(p,mob);
            p.swing(InteractionHand.MAIN_HAND);
        }
        return true;
    }

    static void aim(net.minecraft.world.entity.player.Player p, Vec3 point) {
        var d=point.subtract(p.getEyePosition());
        p.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
        p.setXRot((float)Math.toDegrees(Math.atan2(-d.y,d.horizontalDistance())));
    }

    private static Vec3 logFace(Vec3 from, BlockPos pos) {
        // Aim at the trunk's near side. Its top face is often covered in snow.
        var centre=pos.getCenter();
        var toward=from.subtract(centre).multiply(1,0,1).normalize();
        return centre.add(toward.scale(.45));
    }

    private static void dig(Minecraft mc,BlockPos pos) {
        boolean axe=stage==Stage.TIMBER || stage==Stage.SHOVEL_LOG || clearing;
        boolean snow=stage==Stage.SNOW;
        // Snow above an ice hole must be removed in a separate survival action.
        boolean ice=stage==Stage.WATER && mc.level.getBlockState(pos).is(Blocks.ICE);
        var player=mc.player;
        aim(player,axe ? logFace(player.getEyePosition(),pos) :
                ice ? pos.getCenter() : pos.getBottomCenter().add(0,.1,0));
        if (action==0) {
            if (!player.onGround()) return;
            submit(mc,p->{
                select(p,snow ? MeltOpening::shovel : axe ? s->Equipment.skills(s).contains("gathering") :
                        ice ? s->Equipment.skills(s).contains("mining") : ItemStack::isEmpty);
                p.inventoryMenu.broadcastChanges();
            });
            action++;
            wait=3;
            return;
        }
        if (action==1) {
            submit(mc,p->{
                var world=p.level();
                expect(p.canInteractWithBlock(pos,0),"out of reach "+pos);
                var face=Direction.UP;
                if (axe || ice || snow) {
                    var from=p.getEyePosition();
                    if (snow) expect(MeltOpening.shovel(p.getMainHandItem())
                            && p.getMainHandItem().isCorrectToolForDrops(world.getBlockState(pos)),"invalid snow tool or target "+pos);
                    var hit=world.clip(new net.minecraft.world.level.ClipContext(from,axe ? logFace(from,pos) :
                            snow ? pos.getBottomCenter().add(0,.1,0) : pos.getCenter(),
                            net.minecraft.world.level.ClipContext.Block.OUTLINE,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
                    if (snow && hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) {
                        System.out.println("TAS_OPEN_OCCLUDED target="+pos+" by="+world.getBlockState(hit.getBlockPos()));
                        missed.add(pos);
                        target=null;
                        return;
                    }
                    face=hit.getDirection();
                } else expect(p.getMainHandItem().isEmpty(),"expected empty hand for forage");
                p.gameMode.handleBlockBreakAction(pos,START_DESTROY_BLOCK,face,world.getMaxBuildHeight(),0);
            });
            action++;
            wait=axe ? 28 : 7;
            return;
        }
        if (action==2) {
            submit(mc,p->{
                var world=p.level();
                if (!world.isEmptyBlock(pos) && !water(world,pos))
                    p.gameMode.handleBlockBreakAction(pos,STOP_DESTROY_BLOCK,Direction.UP,world.getMaxBuildHeight(),0);
            });
            action++;
            progress=0;
            wait=17;
            return;
        }
        if (axe && (mc.level.getBlockState(pos).is(BlockTags.LOGS_THAT_BURN)
                || mc.level.getBlockState(pos).is(BlockTags.LEAVES))) {
            expect(++progress<50,"axe did not clear timber "+pos);
            return;
        }
        if (clearing) {
            target=null;
            return;
        }
        if (stage==Stage.WATER && !water(mc.level,pos) && !mc.level.isEmptyBlock(pos)) {
            missed.add(pos);
            System.out.println("TAS_OPEN_MISSED_WATER obstruction="+mc.level.getBlockState(pos)+" pos="+pos);
        }
        if (snow) {
            missed.add(pos);
            expect(mc.level.isEmptyBlock(pos),"snow was not harvested at "+pos);
        }
        if (axe && progress++<6) {
            var stand=pos.below().getY()==player.getBlockY() ? pos.below():pos;
            if (stand(mc.level,stand) && player.position().distanceToSqr(stand.getBottomCenter())>.20)
                mc.options.keyUp.setDown(true);
            return;
        }
        if (axe) expect(++pickups<=(MELT ? 12 : MINE ? 10 : 6),"timber pickup failed");
        target=null;
    }

    static int slot(ServerPlayer p, Predicate<ItemStack> match) {
        for (int i = 0; i < 36; i++) if (match.test(p.getInventory().getItem(i))) return i;
        throw new IllegalStateException("TAS_CHECK_FAIL required item unavailable "+p.getInventory().items);
    }

    static void select(ServerPlayer p, Predicate<ItemStack> match) {
        int i = slot(p, match);
        if (i >= 9) p.inventoryMenu.clicked(i, 8, ClickType.SWAP, p);
        p.getInventory().selected = Math.min(i, 8);
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(p.getInventory().selected));
        expect(match.test(p.getMainHandItem()),"selection");
    }

    static void selectHead(ServerPlayer p, String id) {
        var key=ResourceLocation.fromNamespaceAndPath("the_ancient_souls",id);
        select(p,s -> Equipment.isHead(s) && key.equals(BuiltInRegistries.ITEM.getKey(s.getItem())));
    }

    static void craft(ServerPlayer p, Item... ingredients) {
        var menu = p.containerMenu;
        boolean wide = menu instanceof net.minecraft.world.inventory.CraftingMenu;
        expect((wide || menu == p.inventoryMenu) && menu.getCarried().isEmpty(), "crafting context");
        for (int i=0; i<ingredients.length; i++) {
            Item required = ingredients[i];
            if (required==null) continue; // Empty slot in a shaped recipe.
            int index = slot(p, stack -> stack.is(required));
            // Player inventory starts at 9 in the 2x2 menu and 10 at a workbench.
            int source = (index < 9 ? 36+index : index) + (wide ? 1 : 0);
            menu.clicked(source,0,ClickType.PICKUP,p);
            menu.clicked(i+1,1,ClickType.PICKUP,p);
            if (!menu.getCarried().isEmpty()) menu.clicked(source,0,ClickType.PICKUP,p);
        }
        expect(menu.getSlot(0).hasItem(), "unavailable recipe "+java.util.Arrays.toString(ingredients));
        menu.clicked(0,0,ClickType.QUICK_MOVE,p);
        for (int i=0; i<=(wide?9:4); i++) expect(!menu.getSlot(i).hasItem(),"leftover ingredient");
    }

    static void use(ServerPlayer p, BlockPos at) {
        expect(p.canInteractWithBlock(at,0),"out of reach " + at);
        var hit = new BlockHitResult(at.getCenter().add(0,.5,0),Direction.UP,at,false);
        p.gameMode.useItemOn(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
    }

    static BlockPos place(ServerPlayer p, Item item) {
        select(p, s -> s.is(item));
        var level = p.level();
        for (var dir : DIRS) {
            var at = p.blockPosition().relative(dir);
            if (!stand(level, at) || !replaceable(level,at)
                    || p.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(at))) continue;
            use(p, at.below());
            if (level.getBlockState(at).getBlock().asItem() == item) return at;
        }
        throw new IllegalStateException("TAS_CHECK_FAIL no clear spot for "+item);
    }

    private static void craftStage(ServerPlayer p, Stage now, BlockPos workbench) {
        var stone=Materials.STONE_BLANK.get();
        var stick=Items.STICK;
        var fiber=Materials.PLANT_FIBER.get();
        var inv=p.getInventory();
        switch (now) {
            case TABLE -> {
                craft(p,stone,stick,fiber);
                table=place(p,Materials.ASSEMBLY_TABLE.get().asItem());
            }
            case AXE -> {
                craft(p,stone);
                selectHead(p,"stone_axe_head");
                AssemblyFixture.assembleSelected(p,table);
                expect(Equipment.skills(p.getMainHandItem()).contains("gathering"),"failed to assemble axe");
            }
            case PICK -> {
                craft(p,stone,stone);
                selectHead(p,"stone_pickaxe_head");
                AssemblyFixture.assembleSelected(p,table);
                expect(Equipment.skills(p.getMainHandItem()).contains("mining")
                        && p.getMainHandItem().isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState()),"pick cannot mine iron");
            }
            case BANDAGE -> {
                int before=inv.countItem(Trauma.BANDAGE.get());
                expect(before==0 || spareMade && before==1,"unexpected dressing stock");
                craft(p,fiber,fiber,fiber);
                expect(inv.countItem(Trauma.BANDAGE.get())==before+1,"missing bandage");
            }
            case FIRE -> {
                craft(p,stick,stick,fiber);
                var drill=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls","fire_drill"));
                craft(p,drill,stick,stick,fiber);
                fire=place(p,Items.CAMPFIRE);
                expect(p.level().getBlockState(fire).getValue(net.minecraft.world.level.block.CampfireBlock.LIT),"cold campfire");
            }
            case BED -> {
                // Two different wood species are legal. Track which four boards
                // came from each log so the table and bed use the right stacks.
                Item[] board=new Item[2];
                for (int i=0;i<2;i++) {
                    var log=inv.getItem(slot(p,s->s.is(ItemTags.LOGS_THAT_BURN))).getItem();
                    Item first=i==1 ? board[0] : null;
                    int before=first==null ? 0 : inv.countItem(first);
                    craft(p,log);
                    board[i]=inv.getItem(slot(p,s->s.is(ItemTags.PLANKS) && (!MELT || s.getCount()>=4) &&
                            (s.getItem()!=first || inv.countItem(first)>before))).getItem();
                }
                craft(p,board[0],board[0],board[0],board[0]);
                select(p,s -> s.is(Items.CRAFTING_TABLE));
                use(p,workbench.below());
                expect(p.level().getBlockState(workbench).is(Blocks.CRAFTING_TABLE),"workbench placement "+workbench);
                use(p,workbench);
                expect(p.containerMenu instanceof net.minecraft.world.inventory.CraftingMenu,"cannot access workbench");
                try {
                    craft(p,Items.WHITE_WOOL,Items.WHITE_WOOL,Items.WHITE_WOOL,board[1],board[1],board[1]);
                } finally {
                    p.closeContainer();
                }
                expect(inv.countItem(Items.WHITE_BED)==1,"missing bed");
            }
            default -> throw new IllegalStateException("unexpected craft "+now);
        }
        p.inventoryMenu.broadcastChanges();
    }

    private static void weave(ServerPlayer p) {
        var fiber=Materials.PLANT_FIBER.get();
        for (int i=0;i<12;i++) craft(p,fiber,fiber);
        for (int i=0;i<3;i++) craft(p,Items.STRING,Items.STRING,Items.STRING,Items.STRING);
        expect(p.getInventory().countItem(Items.WHITE_WOOL)==3,"fiber did not yield three wool");
        p.inventoryMenu.broadcastChanges();
    }
}
