package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.landmarks.WayfarerRuin;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.travel.Travel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.OpeningCheck.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Walk from camp to a ruin by spotting visible landmarks. The walk has no access to
 * the world seed, candidate positions or server-side loot until opening a barrel. */
final class ExploringOpening {
    private enum Kind { TOWER, STONE, BARREL, FURNACE }
    private static final Map<BlockPos,Kind> seen=new LinkedHashMap<>();
    private static final Set<BlockPos> done=new HashSet<>(), blocked=new HashSet<>();
    private static final List<BlockPos> views=new ArrayList<>(), shooters=new ArrayList<>(), closeThreats=new ArrayList<>();
    private static final Map<BlockPos,Integer> visits=new LinkedHashMap<>();
    private static BlockPos focus, cache;
    private static Player observer;
    private static Item ore;
    private static long start, nextLook, hold;
    private static boolean warmed, warming, lit, changed, treated;
    private static int legs;

    static Item frostOre() {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls","raw_frost_iron"));
    }

    static void prepare(ServerPlayer p) {
        var stone=Materials.STONE_BLANK.get();
        var fiber=Materials.PLANT_FIBER.get();
        craft(p,stone,Items.STICK,fiber);
        craft(p,stone,null,fiber,fiber);
        var inv=p.getInventory();
        expect(inv.countItem(Materials.ASSEMBLY_TABLE.get().asItem())==1 && inv.countItem(fiber)>=1
                && inv.countItem(Items.STICK)>=5 && inv.items.stream().anyMatch(Equipment::isGuard),
                "missing ruin supplies");
        expect(inv.countItem(Items.RAW_COPPER)+inv.countItem(Items.RAW_IRON)+inv.countItem(frostOre())==0,
                "carrying metal before exploring");
        p.inventoryMenu.broadcastChanges();
        System.out.println("TAS_RUIN_PACK elapsed="+(p.level().getGameTime()-start)+" sticks="+inv.countItem(Items.STICK)
                +" fiber="+inv.countItem(fiber));
    }

    private static Kind kind(BlockState state) {
        if (state.is(Blocks.CYAN_GLAZED_TERRACOTTA)) return Kind.TOWER;
        if (state.is(Travel.WAYSTONE.get())) return Kind.STONE;
        if (state.is(Blocks.BARREL)) return Kind.BARREL;
        if (state.is(Blocks.FURNACE)) return Kind.FURNACE;
        return null;
    }

    private static BlockHitResult sight(Player p, Vec3 eyes, BlockPos pos) {
        var hit=p.level().clip(new ClipContext(eyes,pos.getCenter(),ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,p));
        return hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) ? hit : null;
    }

    static void observe(Minecraft mc,long initial,boolean foraging) {
        start=initial;
        observer=mc.player;
        var level=mc.level;
        long now=level.getGameTime();
        if (nextLook>now) return;
        nextLook=now+12;
        var at=observer.blockPosition();
        // Remember exposed firing positions, but only avoid melee mobs while
        // they are in sight and we're still gathering the first tool materials.
        closeThreats.clear();
        for (var mob:level.getEntitiesOfClass(Monster.class,observer.getBoundingBox().inflate(42),
                m->m.isAlive() && (m instanceof RangedAttackMob || foraging && observer.distanceToSqr(m)<18*18)
                        && observer.hasLineOfSight(m))) {
            var pos=mob.blockPosition();
            if (!(mob instanceof RangedAttackMob)) closeThreats.add(pos.immutable());
            else if (shooters.stream().noneMatch(old->old.distSqr(pos)<36)) {
                shooters.add(pos.immutable());
                System.out.println("TAS_RUIN_SHOOTER elapsed="+(now-start)+" at="+at+" pos="+pos);
                changed=true;
            }
        }
        // Palette pruning costs nothing on sections without any visible landmark candidates.
        // Some server chunks are still resident in the client's loading buffer beyond the fog.
        int radius=mc.options.renderDistance().get()*16-4;
        for(int cx=(at.getX()-radius)>>4;cx<=(at.getX()+radius)>>4;cx++)
            for(int cz=(at.getZ()-radius)>>4;cz<=(at.getZ()+radius)>>4;cz++) {
                if(!level.hasChunk(cx,cz)) continue;
                var chunk=level.getChunk(cx,cz);
                for(int y=Math.max(level.getMinBuildHeight(),at.getY()-36);
                        y<=Math.min(at.getY()+52,level.getMaxBuildHeight()-1);y=(y|15)+1) {
                    var section=chunk.getSection(level.getSectionIndex(y));
                    if(!section.maybeHas(s->kind(s)!=null)) continue;
                    for (int x=0;x<16;x++) for(int z=0;z<16;z++) for(int h=0;h<16;h++) {
                        Kind type=kind(section.getBlockState(x,h,z));
                        if(type==null) continue;
                        var pos=new BlockPos(cx*16+x,(y&~15)+h,cz*16+z);
                        if(seen.containsKey(pos) || pos.distSqr(at)>radius*radius
                                || sight(observer,observer.getEyePosition(),pos)==null) continue;
                        seen.put(pos,type);
                        changed=true;
                        System.out.println("TAS_RUIN_SIGHT elapsed="+(now-start)+" at="+at+" kind="+type+" pos="+pos);
                    }
                }
            }
    }

    static boolean furnaceLit() { return lit; }
    static boolean roaming() { return cache==null; }
    static boolean replan(BlockPos target) { return target!=null && changed; }

    static boolean wantsFire(Player p,float temp) {
        return !warmed && temp<35.45f && p.getInventory().countItem(Items.STICK)>=9
                && p.getInventory().countItem(Materials.PLANT_FIBER.get())>=3;
    }

    static void warming(Minecraft mc) {
        warmed=warming=true;
        hold=mc.level.getGameTime()+1900;
    }

    static boolean busy(Minecraft mc,float temp) {
        long now=mc.level.getGameTime();
        if(warming && (temp>=36.25f || now>=hold)) {
            warming=false;
            hold=0;
            System.out.println("TAS_RUIN_WARM elapsed="+(now-start)+" temperature="+temp);
        }
        if(now<hold) return true;
        if(!OpeningCheck.CAUTIOUS && !treated) {
            treated=true;
            submit(mc,OpeningCheck::dress);
            return true;
        }
        return false;
    }

    static BlockPos forageAim(BlockPos here) {
        return seen.keySet().stream().filter(pos->seen.get(pos)==Kind.BARREL && Double.isFinite(priority(pos,here)))
                .min(Comparator.comparingDouble(here::distSqr)).orElse(null);
    }

    static boolean exposed(BlockPos here,Iterable<BlockPos> route) {
        if (shooters.isEmpty() && closeThreats.isEmpty()) return false;
        for (var step:route) {
            if (impassable(here,step)) return true;
            here=step;
        }
        return false;
    }

    static boolean impassable(BlockPos here,BlockPos next) {
        for(var enemy:shooters) if(next.distSqr(enemy)<27*27 && next.distSqr(enemy)<here.distSqr(enemy)) return true;
        for(var enemy:closeThreats) if(next.distSqr(enemy)<15*15 && next.distSqr(enemy)<here.distSqr(enemy)) return true;
        return blocked.contains(next) || blocked.contains(next.below()) || blocked.contains(next.above());
    }

    static void blocked(BlockPos step) {
        expect(blocked.add(step) && blocked.size()<16,"repeated obstruction "+step);
        System.out.println("TAS_RUIN_BLOCKED step="+step);
    }

    private static double priority(BlockPos pos,BlockPos here) {
        if(done.contains(pos)) return Double.POSITIVE_INFINITY;
        for (var shooter:shooters) if(pos.distSqr(shooter)<26*26) return Double.POSITIVE_INFINITY;
        Kind type=seen.get(pos);
        if(cache!=null && cache.distSqr(pos)>20*20) return Double.POSITIVE_INFINITY;
        double distance=Math.sqrt(here.distSqr(pos));
        return switch(type) {
            case BARREL -> cache==null ? distance-35 : Double.POSITIVE_INFINITY;
            case FURNACE -> cache!=null ? distance-80 : distance+18;
            case TOWER -> distance-25;
            case STONE -> distance<18 && cache==null ? distance-60 : distance-10;
        };
    }

    static void plan(Minecraft mc) {
        var at=observer.blockPosition();
        changed=false;
        focus=seen.keySet().stream().filter(pos->Double.isFinite(priority(pos,at)))
                .min(Comparator.comparingDouble(pos->priority(pos,at))).orElse(null);
        if(focus==null && cache!=null) focus=cache;
        expect(++legs<=72,"no accessible ruin detected from "+views);
        System.out.println("TAS_RUIN_PLAN elapsed="+(mc.level.getGameTime()-start)+" legs="+legs+" target="
                +(focus==null ? "scout" : seen.get(focus)+" "+focus));
    }

    private static boolean clearWorkshop(Level level,BlockPos here) {
        for(var dir:Direction.Plane.HORIZONTAL) {
            var spot=here.relative(dir);
            if(level.isEmptyBlock(spot) && stand(level,spot) && !level.getBlockState(spot.below()).hasBlockEntity()
                    && !level.getBlockState(spot.below()).is(Travel.WAYSTONE.get())) return true;
        }
        return false;
    }

    static double score(Level level,BlockPos here,BlockPos source,int hops) {
        double walk=Math.sqrt(here.distSqr(source));
        if(focus==null) {
            if(walk<22) return walk>4 ? -150+walk : Double.NEGATIVE_INFINITY;
            if(walk>43) return Double.NEGATIVE_INFINITY;
            double nearest=walk;
            for (var old:views) nearest=Math.min(nearest,Math.sqrt(old.distSqr(here)));
            return nearest-.4*(hops-walk)-.2*Math.abs(here.getY()-source.getY())
                    +(level.canSeeSky(here)?5:0)+.16*(here.getY()-source.getY());
        }
        double d=Math.sqrt(focus.distSqr(here));
        Kind kind=seen.get(focus);
        if(kind==Kind.BARREL && cache==null || kind==Kind.FURNACE && cache!=null || kind==Kind.STONE) {
            var eyes=here.getBottomCenter().add(0,observer.getEyeHeight(),0);
            if(eyes.distanceToSqr(focus.getCenter())<16 && sight(observer,eyes,focus)!=null
                    && (kind!=Kind.FURNACE || clearWorkshop(level,here)))
                return 150-hops*.12-Math.abs(2-d);
        }
        if(d>14) return -70-d-hops*.05;
        double nearest=9;
        for (var v:views) nearest=Math.min(nearest,Math.sqrt(v.distSqr(here)));
        double range=kind==Kind.TOWER?9:4;
        return nearest*1.4-Math.abs(d-range)*1.3-hops*.13;
    }

    static void arrive(Minecraft mc) {
        var player=mc.player;
        var here=player.blockPosition();
        views.add(here);
        nextLook=0;
        if(focus==null) return;
        var at=focus;
        var hit=sight(player,player.getEyePosition(),at);
        var type=seen.get(at);
        if(hit!=null && player.canInteractWithBlock(at,0) && (type==Kind.STONE || type==Kind.BARREL && cache==null
                || type==Kind.FURNACE && cache!=null && clearWorkshop(mc.level,here))) {
            aim(player,hit.getLocation());
            hold=mc.level.getGameTime()+10;
            submit(mc,p->interact(p,at,type));
            return;
        }
        if(visits.merge(at,1,Integer::sum)>=7) {
            expect(cache==null,"cannot reach ruin furnace from "+here);
            done.add(at);
        }
    }

    private static void interact(ServerPlayer p,BlockPos at,Kind type) {
        if(!p.canInteractWithBlock(at,0)) return;
        var hit=sight(p,p.getEyePosition(),at);
        if(hit==null) return;
        if(type==Kind.FURNACE) {
            MiningOpening.lightRuinFurnace(p,hit,ore);
            lit=true;
            return;
        }
        expect(p.containerMenu==p.inventoryMenu,"unexpected container");
        p.gameMode.useItemOn(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        done.add(at);
        try {
            if(type==Kind.STONE) {
                if(p.containerMenu!=p.inventoryMenu)
                    System.out.println("TAS_RUIN_ACTIVATE elapsed="+(p.level().getGameTime()-start)+" pos="+at);
                return;
            }
            expect(p.containerMenu instanceof ChestMenu,"barrel did not open");
            if(!WayfarerRuin.isCache(p.level().getBlockEntity(at))) return;
            var menu=p.containerMenu;
            for(int i=0;i<27;i++) {
                var stack=menu.getSlot(i).getItem();
                if(stack.is(Items.CHARCOAL)) {
                    menu.clicked(i,0,ClickType.QUICK_MOVE,p);
                    expect(!menu.getSlot(i).hasItem(),"cache fuel did not transfer");
                    continue;
                }
                if(!stack.is(Items.RAW_COPPER) && !stack.is(Items.RAW_IRON) && !stack.is(frostOre())) continue;
                if(ore==null) ore=stack.getItem();
                expect(stack.is(ore),"mixed metal cache");
                menu.clicked(i,0,ClickType.QUICK_MOVE,p);
                expect(!menu.getSlot(i).hasItem(),"cache ore did not transfer");
            }
            expect(ore!=null && p.getInventory().countItem(ore)>=2,"not enough metal in barrel");
            expect(p.getInventory().countItem(Items.CHARCOAL)==1,"missing ruin fuel");
            cache=at;
            report(p,"RUIN_CACHE");
            System.out.println("TAS_RUIN_CACHE elapsed="+(p.level().getGameTime()-start)+" barrel="+at
                    +" ore="+ore+" count="+p.getInventory().countItem(ore)+" charcoal=1");
        } finally {
            if(p.containerMenu!=p.inventoryMenu) p.closeContainer();
            p.inventoryMenu.broadcastChanges();
        }
    }
}
