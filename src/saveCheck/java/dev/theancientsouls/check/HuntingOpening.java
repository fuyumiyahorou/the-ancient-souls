package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.ecology.RockDen;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.OpeningCheck.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** A hunt starts with a sighting. Never ask the generator for candidate coordinates,
 * load a distant chunk, create a mob or attack through the roof of a den. */
final class HuntingOpening {
    private enum Phase { SCOUT, VIEW, RETREAT, WAKE, LOOT, SALVAGE, QUARRY, GATHER, RALLY, CAMP }
    private static Phase phase=Phase.SCOUT;
    private static final List<BlockPos> clues=new ArrayList<>(), roofs=new ArrayList<>(), views=new ArrayList<>();
    private static final Set<BlockPos> dens=new HashSet<>(), skipped=new HashSet<>();
    private static long start, nextLook, hold, dodge, heavy;
    private static BlockPos focus, den, salvage, waiting, nearbyShooter;
    private static final java.util.Map<BlockPos,Integer> inspections=new java.util.HashMap<>();
    private static volatile BlockPos kill;
    private static volatile int cracked=-1, kills;
    private static int looted, attempts, legs, triaged;
    private static boolean cutting, warming, warmed, dangerChanged;
    private static final List<BlockPos> archers=new ArrayList<>();
    private static final Set<BlockPos> blockedSteps=new HashSet<>();
    private static Player observer;

    static Item shell() {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls","rock_shell"));
    }

    // Only for the isolated -PverifySave=tor -PtorPickup fixture, never an opening run.
    static void oneShellFixture(Minecraft mc) {
        start=mc.level.getGameTime();
        observe(mc);
        kill=mc.player.blockPosition();
        kills=looted=triaged=attempts=1;
        den=nearest(dens,kill);
        expect(den!=null,"fixture cannot see a den");
        System.out.println("TAS_CHECK_TOR_PICKUP_FIXTURE shells=1 pick=stone");
    }

    static void listen(long initial) {
        start=initial;
        NeoForge.EVENT_BUS.addListener(HuntingOpening::killed);
        NeoForge.EVENT_BUS.addListener(HuntingOpening::crack);
    }

    private static void killed(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof RockBeast beast)
                || !(event.getSource().getDirectEntity() instanceof net.minecraft.server.level.ServerPlayer p)) return;
        kill=beast.blockPosition().immutable();
        kills++;
        System.out.println("TAS_HUNT_KILL elapsed="+(p.level().getGameTime()-start)+" mob="+beast.getId()
                +" pos="+kill+" kills="+kills+" carried="+p.getInventory().countItem(shell()));
    }

    private static void crack(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof RockBeast beast && event.getNewDamage()>0
                && event.getSource().getDirectEntity() instanceof net.minecraft.server.level.ServerPlayer p
                && MiningOpening.pick(p.getMainHandItem())) {
            cracked=beast.getId();
            System.out.println("TAS_HUNT_CRACK elapsed="+(p.level().getGameTime()-start)+" mob="+cracked);
        }
    }

    static boolean firstAid(Minecraft mc) {
        if (kills<=triaged) return false;
        triaged=kills;
        submit(mc,OpeningCheck::dress);
        return true;
    }

    static boolean ready(Player p) { return kills>0 && p.getInventory().countItem(shell())>=2; }

    private static boolean working, provisioned;
    private static int faces, returns, pickups;
    private static final Set<BlockPos> missedFaces=new HashSet<>();

    static boolean provisioned(Player p) { return provisioned && ready(p); }

    static int stoneCount(Player p) {
        return p.getInventory().items.stream().filter(s->s.is(ItemTags.STONE_CRAFTING_MATERIALS))
                .mapToInt(ItemStack::getCount).sum();
    }

    // Every slot in the vanilla furnace recipe accepts the stone crafting tag.
    // Click actual stacks, including mixtures of cobble and cobbled deepslate.
    static Item[] furnaceRecipe(Player p) {
        Item[] cells=new Item[9];
        int index=0;
        for (var stack:p.getInventory().items) {
            if (!stack.is(ItemTags.STONE_CRAFTING_MATERIALS)) continue;
            for (int n=0;n<stack.getCount() && index<9;n++) {
                if (index==4) index++;
                cells[index++]=stack.getItem();
            }
        }
        expect(index==9,"not enough gathered stone to craft the furnace");
        System.out.println("TAS_HUNT_FURNACE ingredients="+java.util.Arrays.toString(cells));
        return cells;
    }

    static boolean stone(BlockState state) {
        return state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)
                || state.is(Blocks.COBBLED_DEEPSLATE) || state.is(Blocks.COBBLESTONE) || state.is(Blocks.BLACKSTONE);
    }

    private static boolean stoneRay(Vec3 eyes,BlockPos pos) {
        var ray=observer.level().clip(new ClipContext(eyes,pos.getCenter(),ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,observer));
        return ray.getType()==HitResult.Type.BLOCK && ray.getBlockPos().equals(pos);
    }

    // Gather only visible faces of the outcrop. Leave the floor and the nest
    // intact. If the outcrop is inaccessible, fall back to the usual stone dig.
    private static void quarry(Minecraft mc) {
        var here=observer.blockPosition();
        focus=den!=null ? den : kill!=null ? kill : here;
        if (stoneCount(observer)<8 && ++faces<=28) {
            for (var drop:mc.level.getEntitiesOfClass(ItemEntity.class,observer.getBoundingBox().inflate(9),
                    item->item.getItem().is(ItemTags.STONE_CRAFTING_MATERIALS) && observer.hasLineOfSight(item))) {
                if (pickups++>=2) break;
                phase=Phase.GATHER;
                focus=drop.blockPosition().immutable();
                return;
            }
            pickups=0;
            BlockPos best=null;
            double cost=Double.POSITIVE_INFINITY;
            int floor=den!=null ? den.getY()+1 : focus.getY();
            var base=new BlockPos(focus.getX(),floor,focus.getZ());
            for (var pos:BlockPos.betweenClosed(base.offset(-6,0,-6),base.offset(6,2,6))) {
                double d=here.distSqr(pos)+(pos.getY()-floor)*2;
                if (d>=cost || missedFaces.contains(pos) || !mc.level.isLoaded(pos)
                        || !stone(mc.level.getBlockState(pos)) || !stoneRay(observer.getEyePosition(),pos)) continue;
                cost=d;
                best=pos.immutable();
            }
            if (best!=null) {
                phase=Phase.QUARRY;
                focus=best;
                return;
            }
            if (returns++<2 && here.distSqr(focus)>10) {
                phase=Phase.RALLY;
                return;
            }
        }
        phase=Phase.CAMP;
        System.out.println("TAS_HUNT_STONE elapsed="+(mc.level.getGameTime()-start)+" gathered="+stoneCount(observer)
                +" attempts="+faces+" fallback="+(stoneCount(observer)<8));
    }

    private static double workshop(Level level,BlockPos here,int hops) {
        if (hops>12) return Double.NEGATIVE_INFINITY;
        int spaces=0;
        for (var side:Direction.Plane.HORIZONTAL) {
            var cell=here.relative(side);
            if (stand(level,cell) && level.isEmptyBlock(cell)
                    && !level.getBlockState(cell.below()).is(RockDen.BLOCK.get())) spaces++;
        }
        return (spaces>=3 ? 40 : spaces*6)-hops;
    }

    private static boolean marker(BlockState s) {
        return s.is(RockDen.BLOCK.get()) || s.is(Blocks.TUFF) || s.is(Blocks.COBBLED_DEEPSLATE)
                || s.is(Blocks.DRIPSTONE_BLOCK);
    }

    private static boolean visible(Player p,BlockPos pos) {
        // A den is flush with the floor. A centre ray would hit the previous floor
        // block first, even when the top of the den is clearly visible.
        var face=p.level().getBlockState(pos).is(RockDen.BLOCK.get())
                ? pos.getCenter().add(0,.499,0) : pos.getCenter();
        var hit=p.level().clip(new ClipContext(p.getEyePosition(),face,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,p));
        return hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }

    // A cheap palette check skips entire sections. Only record blocks which the
    // player's own line of sight hits first, never a matching block behind them.
    static void observe(Minecraft mc) {
        var p=mc.player;
        var level=mc.level;
        long time=level.getGameTime();
        if (time<nextLook) return;
        nextLook=time+(roaming() ? 12 : 24);
        nearbyShooter=null;
        for (var shooter:level.getEntitiesOfClass(Monster.class,p.getBoundingBox().inflate(44),
                m->m instanceof RangedAttackMob && m.isAlive() && p.hasLineOfSight(m))) {
            var seen=shooter.blockPosition().immutable();
            if (p.distanceToSqr(shooter)<26*26 && (nearbyShooter==null
                    || p.blockPosition().distSqr(seen)<p.blockPosition().distSqr(nearbyShooter))) nearbyShooter=seen;
            if (archers.stream().anyMatch(old->seen.distSqr(old)<36)) continue;
            archers.add(seen);
            dangerChanged=true;
            System.out.println("TAS_HUNT_RANGED elapsed="+(time-start)+" at="+seen);
        }
        var at=p.blockPosition();
        for (int cx=(at.getX()-68)>>4;cx<=(at.getX()+68)>>4;cx++)
            for (int cz=(at.getZ()-68)>>4;cz<=(at.getZ()+68)>>4;cz++) {
                if (!level.hasChunk(cx,cz)) continue;
                var chunk=level.getChunk(cx,cz);
                for (int y=Math.max(at.getY()-23,level.getMinBuildHeight());y<=Math.min(at.getY()+26,level.getMaxBuildHeight()-1);y=(y|15)+1) {
                    var section=chunk.getSection(level.getSectionIndex(y));
                    if (!section.maybeHas(HuntingOpening::marker)) continue;
                    for (int x=0;x<16;x++) for (int z=0;z<16;z++) for (int h=0;h<16;h++) {
                        var state=section.getBlockState(x,h,z);
                        if (!marker(state) || state.is(Blocks.DRIPSTONE_BLOCK) && (y&~15)+h < 61) continue;
                        var pos=new BlockPos((cx<<4)+x,(y&~15)+h,(cz<<4)+z);
                        boolean nest=state.is(RockDen.BLOCK.get());
                        var landmarks=state.is(Blocks.DRIPSTONE_BLOCK) ? roofs : clues;
                        if (at.distSqr(pos)>68*68 || (nest ? dens.contains(pos) :
                                landmarks.stream().anyMatch(old->old.distSqr(pos)<100)) || !visible(p,pos)) continue;
                        if (nest) dens.add(pos);
                        else landmarks.add(pos);
                        System.out.println("TAS_HUNT_SIGHT elapsed="+(time-start)+" at="+at+" block="+state.getBlock()+" target="+pos);
                    }
                }
            }
    }

    private static boolean exposed(BlockPos pos) {
        for (var seen:archers) if (pos.distSqr(seen)<27*27) return true;
        return false;
    }

    private static BlockPos nearest(Iterable<BlockPos> candidates,BlockPos at) {
        BlockPos best=null;
        for (var pos:candidates)
            if (!skipped.contains(pos) && !exposed(pos) && (best==null || pos.distSqr(at)<best.distSqr(at))) best=pos;
        return best;
    }

    private static BlockPos clue(BlockPos here) {
        // A single orange roof out on a dune is worth checking. A continuous
        // field of dripstone is usually a cave, not a group of occupied dens.
        var strong=nearest(clues,here);
        if (strong!=null) return strong;
        BlockPos best=null;
        for (var at:roofs) {
            if (skipped.contains(at) || exposed(at) || best!=null && at.distSqr(here)>=best.distSqr(here)) continue;
            int nearby=0;
            for (var other:roofs) if (at.distSqr(other)<48*48 && ++nearby>2) break;
            if (nearby<=2) best=at;
        }
        return best;
    }

    static boolean replan(Minecraft mc,BlockPos target) {
        observe(mc);
        if (target==null) return false;
        var at=mc.player.blockPosition();
        if (nearbyShooter!=null && roaming()) return true;
        if (ready(mc.player) && (phase==Phase.LOOT || phase==Phase.SALVAGE)) return true;
        if (kills>looted || dangerChanged && roaming() || phase==Phase.SCOUT && clue(at)!=null) return true;
        return (phase==Phase.SCOUT || phase==Phase.VIEW) && nearest(dens,at)!=null;
    }

    static void interrupt(Minecraft mc) {
        if (cutting || working) MiningOpening.interrupt(mc);
        cutting=working=warming=false;
        waiting=null;
        hold=0;
    }

    static boolean roaming() { return phase==Phase.SCOUT || phase==Phase.VIEW; }

    static boolean wantsFire(Player p,float temperature) {
        return !warmed && roaming() && kill==null && temperature<35.45f
                && p.getInventory().countItem(Items.STICK)>=9 && p.getInventory().countItem(Materials.PLANT_FIBER.get())>=3;
    }

    static void warming(Minecraft mc) {
        warmed=warming=true;
        hold=mc.level.getGameTime()+1900;
    }

    static void blocked(BlockPos step) {
        expect(blockedSteps.add(step) && blockedSteps.size()<12,"repeatedly blocked at "+step);
        System.out.println("TAS_HUNT_BLOCKED step="+step);
    }

    static boolean impassable(BlockPos here,BlockPos next) {
        // Avoid the approach to a patrol visible from a previous observation point.
        if (roaming()) for (var danger:archers) {
            double to=next.distSqr(danger);
            if (to<28*28 && to+2<here.distSqr(danger)) return true;
        }
        return blockedSteps.contains(next) || blockedSteps.contains(next.above()) || blockedSteps.contains(next.below());
    }

    static boolean busy(Minecraft mc,float temperature) {
        long now=mc.level.getGameTime();
        if (warming) {
            if (temperature<36.25f && now<hold) return true;
            warming=false;
            hold=0;
            System.out.println("TAS_HUNT_WARM elapsed="+(now-start)+" temperature="+temperature);
        }
        if (working) {
            if (MiningOpening.harvest(mc,focus,false)) {
                working=false;
                hold=now+13;
                System.out.println("TAS_HUNT_QUARRY elapsed="+(now-start)+" at="+focus+" carried="+stoneCount(mc.player));
            }
            return true;
        }
        if (cutting) {
            if (MiningOpening.harvest(mc,salvage,true)) {
                cutting=false;
                hold=now+14;
                if (mc.level.isEmptyBlock(salvage)) {
                    System.out.println("TAS_HUNT_SALVAGE elapsed="+(now-start)+" at="+salvage);
                    skipped.add(salvage);
                    // The drop may sit a block below the lip, hidden while
                    // standing at pick range. Walk to the spot we just mined.
                    kill=salvage;
                    attempts=0;
                    salvage=null;
                }
            }
            return true;
        }
        if (waiting!=null) {
            aim(mc.player,waiting.above().getCenter());
            if (now<hold) return true;
            System.out.println("TAS_HUNT_NO_WAKE at="+waiting+" elapsed="+(now-start));
            skipped.add(waiting);
            waiting=null;
        }
        return now<hold;
    }

    static void plan(Minecraft mc) {
        observer=mc.player;
        dangerChanged=false;
        var here=observer.blockPosition();
        if (kills>looted) {
            looted=kills;
            attempts=0;
            if (den==null) den=nearest(dens,kill);
        }
        if (ready(observer)) { quarry(mc); return; }
        int shells=observer.getInventory().countItem(shell());
        if (kill!=null && attempts<8) {
            var drops=mc.level.getEntitiesOfClass(ItemEntity.class,observer.getBoundingBox().inflate(16),
                    item->item.getItem().is(shell()) && observer.hasLineOfSight(item));
            if (!drops.isEmpty() || shells==0 || attempts==0) {
                phase=Phase.LOOT;
                focus=drops.isEmpty() ? kill : drops.getFirst().blockPosition();
                attempts++;
                return;
            }
            // A kill rolls one to three scutes. Only if short, take the extra
            // scute from the visible nest after its guardian has been slain.
            if (den!=null && kill.distSqr(den)<17*17 && !skipped.contains(den) && mc.level.isLoaded(den)
                    && mc.level.getBlockState(den).is(RockDen.BLOCK.get())) {
                focus=den;
                phase=Phase.SALVAGE;
                attempts++;
                return;
            }
        }
        if (kill!=null) {
            if (den!=null) skipped.add(den);
            System.out.println("TAS_HUNT_CONTINUE shells="+shells+" from="+kill);
            kill=null;
        }
        // Once crossbowmen are close, take cover before looking for more
        // stone. A retreat may go sideways around a cliff or a patrol.
        if (nearbyShooter!=null) {
            phase=Phase.RETREAT;
            focus=nearbyShooter;
            System.out.println("TAS_HUNT_RETREAT elapsed="+(mc.level.getGameTime()-start)+" from="+focus);
            return;
        }
        den=nearest(dens,here);
        if (den!=null) { phase=Phase.WAKE; focus=den; }
        else {
            focus=clue(here);
            phase=focus==null ? Phase.SCOUT : Phase.VIEW;
        }
        expect(++legs<=54,"no reachable visible den, sightings="+clues+" nests="+dens);
        System.out.println("TAS_HUNT_ROUTE elapsed="+(mc.level.getGameTime()-start)+" phase="+phase+" focus="+focus+" legs="+legs);
    }

    private static boolean clearRay(BlockPos from,BlockPos nest,boolean harvest) {
        var ray=observer.level().clip(new ClipContext(from.getBottomCenter().add(0,observer.getEyeHeight(),0),
                harvest ? nest.getCenter().add(0,.499,0) : nest.above().getCenter(),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,observer));
        return harvest ? ray.getType()==HitResult.Type.BLOCK && ray.getBlockPos().equals(nest)
                : ray.getType()==HitResult.Type.MISS;
    }

    // Candidates are foot positions reached by OpeningCheck's walkable flood fill.
    // A remembered stone outcrop is a cue to look around, not a known nest.
    static double score(Level level,BlockPos here,BlockPos source,int hops) {
        double walk=Math.sqrt(here.distSqr(source));
        if (phase==Phase.SCOUT) {
            if (walk<22) return walk>4 ? -100+walk : Double.NEGATIVE_INFINITY;
            if (walk>40) return Double.NEGATIVE_INFINITY;
            double spacing=walk;
            for (var v:views) spacing=Math.min(spacing,Math.sqrt(here.distSqr(v)));
            // Prefer open, gently rolling ground. A tall peak is a poor lookout
            // when the only approach requires a long detour up a cliff.
            double slope=Math.abs(here.getY()-source.getY())*.6;
            double detour=Math.max(0,hops-walk)*.35;
            return spacing-slope-detour-Math.max(0,here.getY()-85)*.32+(level.canSeeSky(here)?5:0);
        }
        double d=Math.sqrt(here.distSqr(focus));
        if (phase==Phase.RETREAT) {
            if (hops>15) return Double.NEGATIVE_INFINITY;
            double nearest=d;
            for (var archer:archers) nearest=Math.min(nearest,Math.sqrt(archer.distSqr(here)));
            var ray=level.clip(new ClipContext(focus.above().getCenter(),here.above().getCenter(),
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,observer));
            double cover=ray.getType()==HitResult.Type.BLOCK ? 6 : 0;
            return nearest+d*.35+cover-hops*.15;
        }
        if (phase==Phase.CAMP) return workshop(level,here,hops);
        if (phase==Phase.RALLY) return -Math.abs(d-2)-hops*.04;
        if (phase==Phase.QUARRY) {
            int high=focus.getY()-here.getY();
            if (high<0 || high>2 || d>3.5 || !stoneRay(here.getBottomCenter().add(0,observer.getEyeHeight(),0),focus))
                return -100-hops;
            return -d-hops*.09;
        }
        if (phase==Phase.LOOT || phase==Phase.GATHER) return -d-walk*.01;
        if (phase==Phase.SALVAGE) {
            if (d>3.7 || here.equals(focus.above()) || !clearRay(here,focus,true)) return -100-d;
            return -Math.abs(2-d)-walk*.12;
        }
        if (phase==Phase.WAKE) {
            if (d<5 || d>13 || !clearRay(here,focus,false)) return -100-d;
            // Leave a dry, level lane for the first backward dodge. On an
            // uneven slope the usual two-block retreat can be impossible.
            var away=here.getBottomCenter().subtract(focus.getBottomCenter()).multiply(1,0,1).normalize();
            int length=0;
            while (length<5 && stand(level,BlockPos.containing(here.getBottomCenter().add(away.scale(length+1))))) length++;
            return Math.min(length,4)*2.5-Math.abs(d-7)-walk*.12-2*Math.abs(here.getY()-focus.getY()-1);
        }
        if (d<4 || d>14) return -100-d;
        double spacing=12;
        for (var v:views) spacing=Math.min(spacing,Math.sqrt(here.distSqr(v)));
        return spacing*2-Math.abs(d-8)-hops*.15-1.4*Math.abs(here.getY()-focus.getY());
    }

    static void arrive(Minecraft mc,BlockPos target) {
        var p=mc.player;
        var here=p.blockPosition();
        long now=mc.level.getGameTime();
        nextLook=0;
        observe(mc);
        if (phase==Phase.CAMP) {
            provisioned=true;
        } else if (phase==Phase.RETREAT) {
            hold=now+1;
        } else if (phase==Phase.RALLY || phase==Phase.GATHER) {
            hold=now+8;
        } else if (phase==Phase.QUARRY) {
            if (focus.getY()<here.getY() || !p.canInteractWithBlock(focus,0) || !stone(mc.level.getBlockState(focus))
                    || !stoneRay(p.getEyePosition(),focus)) {
                missedFaces.add(focus);
            } else if (!MiningOpening.pick(p.getMainHandItem())) {
                submit(mc,u->select(u,MiningOpening::pick));
                hold=now+5;
            } else working=true;
        } else if (phase==Phase.LOOT) {
            hold=now+14;
            System.out.println("TAS_HUNT_LOOT elapsed="+(now-start)+" target="+target+" shells="+p.getInventory().countItem(shell()));
        } else if (phase==Phase.SALVAGE) {
            if (!here.equals(focus.above()) && p.canInteractWithBlock(focus,0) && visible(p,focus)) {
                if (!MiningOpening.pick(p.getMainHandItem())) {
                    submit(mc,u->select(u,MiningOpening::pick));
                    hold=now+5;
                } else {
                    salvage=focus;
                    cutting=true;
                }
            }
        } else if (phase==Phase.WAKE) {
            double d=p.distanceToSqr(focus.above().getCenter());
            if (d>=16 && d<=225 && clearRay(here,focus,false)) {
                waiting=focus;
                hold=now+225;
                System.out.println("TAS_HUNT_WAIT elapsed="+(now-start)+" at="+here+" nest="+waiting);
            } else skipped.add(focus);
        } else {
            boolean repeated=views.contains(here);
            views.add(here);
            // A cliff or a patrol can prevent reaching any point inside the
            // viewing radius. Count the visit even if the best path stopped short.
            if (focus!=null && (repeated || inspections.merge(focus,1,Integer::sum)>=7)) {
                System.out.println("TAS_HUNT_SKIP elapsed="+(now-start)+" landmark="+focus+" from="+here);
                skipped.add(focus);
                for (var roof:roofs) if (roof.distSqr(focus)<12*12) skipped.add(roof);
            }
            hold=now+3;
        }
    }

    private static BlockPos escape;
    private static long until;

    // On rough slopes the regular two-block dodge has nowhere safe to land.
    // Use part of the axe wind-up to turn and walk one legal step instead.
    private static void sidestep(Minecraft mc,Mob mob,long now) {
        var p=mc.player;
        if (now>=until || escape==null || !stand(mc.level,escape)
                || escape.getBottomCenter().subtract(p.position()).horizontalDistance()<.28) {
            escape=null;
            if (!p.onGround() || p.distanceToSqr(mob)>10) return;
            var here=p.blockPosition();
            double best=p.distanceToSqr(mob);
            for (var side:Direction.Plane.HORIZONTAL) {
                var at=here.relative(side);
                if (!mc.level.isLoaded(at)) continue;
                if (!stand(mc.level,at)) {
                    if (clear(mc.level,here.above(2)) && stand(mc.level,at.above())) at=at.above();
                    else if (clear(mc.level,at.above()) && stand(mc.level,at.below())) at=at.below();
                    else continue;
                }
                double d=at.getBottomCenter().distanceToSqr(mob.position());
                if (d>best) { best=d; escape=at; }
            }
            if (escape==null) return;
            until=now+8;
            System.out.println("TAS_HUNT_STEP elapsed="+(now-start)+" from="+here+" to="+escape);
        }
        aim(p,escape.getBottomCenter().add(0,1,0));
        mc.options.keyUp.setDown(true);
        if (p.onGround() && escape.getY()>p.getY()+.35) mc.options.keyJump.setDown(true);
    }

    static void fight(Minecraft mc,Mob mob,boolean inReach,Predicate<ItemStack> axe) {
        var p=mc.player;
        long now=mc.level.getGameTime();
        Predicate<ItemStack> preferred=cracked==mob.getId() ? axe : MiningOpening::pick;
        if (!preferred.test(p.getMainHandItem()) && p.getInventory().items.stream().anyMatch(preferred)) {
            submit(mc,u->select(u,preferred));
            return;
        }
        if (p.getAttackStrengthScale(.5f)<.77f && !mc.options.keyDown.isDown()
                && !mc.options.keyLeft.isDown() && !mc.options.keyRight.isDown()) {
            sidestep(mc,mob,now);
            return;
        }
        if (inReach && p.getAttackStrengthScale(.5f)>=.99f) {
            if (axe.test(p.getMainHandItem()) && Combat.stamina(p)>=21 && now>=heavy) {
                // Real client key bindings, including server aim, stamina and cooldown checks.
                KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_G));
                heavy=now+20;
                System.out.println("TAS_HUNT_HEAVY elapsed="+(now-start)+" target="+mob.getId());
            } else if (now>=heavy-16) {
                mc.gameMode.attack(p,mob);
                p.swing(InteractionHand.MAIN_HAND);
                System.out.println("TAS_HUNT_SWING elapsed="+(now-start)+" target="+mob.getId()+" weapon="+p.getMainHandItem().getItem());
            }
        }
        if (now>=dodge && p.onGround() && p.distanceToSqr(mob)<2.6*2.6 && Combat.stamina(p)>=45
                && (mc.options.keyDown.isDown() || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown())) {
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_V));
            dodge=now+18;
            System.out.println("TAS_HUNT_DODGE elapsed="+(now-start));
        }
    }
}
