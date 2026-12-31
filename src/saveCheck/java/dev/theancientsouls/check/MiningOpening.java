package dev.theancientsouls.check;

import static dev.theancientsouls.check.OpeningCheck.*;
import static dev.theancientsouls.check.SaveCheck.expect;
import static net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.*;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.survival.Survival;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Optional continuation of OpeningCheck. Mine only exposed faces, then use normal
 * crafting and furnace menus. The tunnel descends to copper country by one-block steps. */
final class MiningOpening {
    private static final boolean HUNT = Boolean.getBoolean("tas.huntingOpening");
    static final int PATCHES = Boolean.getBoolean("tas.fieldRepair") ? 3 : 0;
    private enum Phase { DIG, WORKBENCH, FURNACE, SMELT, ASSEMBLY, SWORD, DONE }
    private static Phase phase = Phase.DIG;
    private static Direction forward;
    private static final Set<Direction> blocked = new HashSet<>();
    private static final Set<BlockPos> trail = new HashSet<>();
    private static BlockPos mining, walking, furnace, table;
    private static BlockState original;
    private static Direction face;
    private static long breakAt, litAt;
    private static int delay, moves, dug, strokes, tries, looseWait, cuts, reroutes, placementTicks;
    private static boolean stopping;
    private static int swimming;
    private static Item raw, ingot;
    private static String metal;
    private static final Direction[] DIRS = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    private static boolean ore(BlockState state) {
        return state.is(BlockTags.COPPER_ORES) || state.is(BlockTags.IRON_ORES);
    }

    // Called only from the walkable-surface search. Do not look behind walls.
    static boolean hasSurfaceOre(Level level, BlockPos here) {
        for (var dir : DIRS) {
            var at = here.relative(dir);
            if (level.isLoaded(at) && (ore(level.getBlockState(at)) || ore(level.getBlockState(at.above())))) return true;
        }
        return false;
    }

    static double siteScore(Level level, BlockPos pos, BlockPos source) {
        if (pos.distManhattan(source)>35) return Double.NEGATIVE_INFINITY;
        var ground = level.getBlockState(pos.below());
        if (!ground.is(Blocks.STONE) && !ground.is(BlockTags.DIRT) && !ground.is(Blocks.SAND)
                && !ground.is(Blocks.SANDSTONE)) return Double.NEGATIVE_INFINITY;
        // In loose dunes, prefer a visibly solid outcrop or a sheltered rock
        // shelf. Only score the floor the player could actually walk on.
        double stability=ground.is(Blocks.STONE) ? 12 : ground.is(Blocks.SANDSTONE) ? 6
                : ground.is(Blocks.SAND) ? -9 : 0;
        if (level.getBiome(pos).value().getBaseTemperature()>=.9F && !level.canSeeSky(pos)) stability+=4;
        return stability - Math.abs(pos.getY()-48) - pos.distManhattan(source)*.42;
    }

    static boolean pick(ItemStack stack) {
        return !stack.isEmpty() && Equipment.skills(stack).contains("mining") && !Equipment.broken(stack);
    }

    static void prepare(ServerPlayer p) {
        var stone = Materials.STONE_BLANK.get();
        var fiber = Materials.PLANT_FIBER.get();
        var station = Materials.ASSEMBLY_TABLE.get().asItem();
        // Two spares, made from extra forage. Repair supplies are a separate optional cost.
        craft(p, stone, Items.STICK, fiber);
        var depot = place(p, station);
        for (int i=0; i<2; i++) {
            craft(p, stone, stone);
            selectHead(p,"stone_pickaxe_head");
            AssemblyFixture.assembleSelected(p,depot);
            expect(pick(p.getMainHandItem()), "could not assemble spare pick");
        }
        craft(p, stone, Items.STICK, fiber);
        craft(p, stone, null, fiber, fiber);
        var inv = p.getInventory();
        var log = inv.getItem(slot(p, s -> s.is(ItemTags.LOGS_THAT_BURN))).getItem();
        craft(p, log);
        var plank = inv.getItem(slot(p, s -> s.is(ItemTags.PLANKS) && s.getCount()>=4)).getItem();
        craft(p, plank, plank, plank, plank);
        if (PATCHES>0) {
            int stones=inv.countItem(stone), fibers=inv.countItem(fiber);
            expect(stones>=PATCHES && fibers>PATCHES, "not enough surplus for the field kits");
            for (int i=0; i<PATCHES; i++) craft(p,stone,fiber);
            expect(inv.countItem(Equipment.FIELD_PATCH.get())==PATCHES && inv.countItem(stone)==stones-PATCHES
                    && inv.countItem(fiber)==fibers-PATCHES, "field patch recipe or costs");
            System.out.println("TAS_MINE_KITS crafted="+PATCHES+" stone="+stones+"->"+inv.countItem(stone)
                    +" fiber="+fibers+"->"+inv.countItem(fiber));
        }
        expect(inv.countItem(station) == 1 && inv.countItem(Items.CRAFTING_TABLE) == 1
                && inv.items.stream().anyMatch(Equipment::isGuard) && inv.countItem(fiber)>=1
                && inv.countItem(Items.STICK)>=5, "missing mining supplies");
        p.inventoryMenu.broadcastChanges();
    }

    static void begin(ServerPlayer p) {
        select(p, MiningOpening::pick);
        trail.add(p.blockPosition().immutable());
        var requested = System.getProperty("tas.digDirection", "north");
        forward = switch (requested.toLowerCase(java.util.Locale.ROOT)) {
            case "north" -> Direction.NORTH;
            case "south" -> Direction.SOUTH;
            case "west" -> Direction.WEST;
            case "east" -> Direction.EAST;
            default -> throw new IllegalArgumentException("Invalid tas.digDirection " + requested);
        };
        if (HUNT) {
            expect(HuntingOpening.ready(p), "no hunted copper at workshop");
            cuts=looseWait=0;
            metal="copper";
            raw=HuntingOpening.shell();
            ingot=Items.COPPER_INGOT;
            report(p,"HUNTED_SHELL");
            System.out.println("TAS_HUNT_START_WORKSHOP pos="+p.blockPosition()+" shells="+p.getInventory().countItem(raw)+" "+supplies(p));
            return;
        }
        boolean surface = false;
        for (var dir : DIRS) {
            var at = p.blockPosition().relative(dir);
            if (p.level().isLoaded(at) && (ore(p.level().getBlockState(at)) || ore(p.level().getBlockState(at.above())))) {
                forward = dir;
                surface = true;
                break;
            }
        }
        System.out.println("TAS_MINE_START "+p.blockPosition()+" forward="+forward+" requested="+requested
                +" surfaceOre="+surface+" "+supplies(p));
    }

    private static String supplies(Player p) {
        var inv = p.getInventory();
        return "cobble="+inv.countItem(Items.COBBLESTONE)+" rawIron="+inv.countItem(Items.RAW_IRON)
            +" rawCopper="+inv.countItem(Items.RAW_COPPER)+" picks="+inv.items.stream()
            .filter(MiningOpening::pick).map(s -> (s.getMaxDamage()-1-s.getDamageValue())).toList()
            +" sticks="+inv.countItem(Items.STICK)
            +(PATCHES==0 ? "" : " kits="+inv.countItem(Equipment.FIELD_PATCH.get())
                +" fiber="+inv.countItem(Materials.PLANT_FIBER.get()));
    }

    // One kit per pick, while its head has one use left. The last point on the
    // assembled item is reserved for its broken state. Leave the sword binding alone.
    private static boolean needsPatch(Player p) {
        var held=p.getMainHandItem();
        if (PATCHES==0 || !pick(held) || held.getMaxDamage()-1-held.getDamageValue()>1) return false;
        var inv=p.getInventory();
        return inv.countItem(Equipment.FIELD_PATCH.get())>=inv.items.stream().filter(MiningOpening::pick).count();
    }

    private static void patch(ServerPlayer p, long start) {
        var menu=p.inventoryMenu;
        var inv=p.getInventory();
        expect(p.containerMenu==menu && menu.getCarried().isEmpty() && needsPatch(p), "field repair context changed");
        var previous=p.getOffhandItem().copy();
        var patch=Equipment.FIELD_PATCH.get();
        int slot=slot(p,s -> s.is(patch));
        int source=slot<9 ? slot+36 : slot;
        int kits=inv.countItem(patch);
        int fiber=inv.countItem(Materials.PLANT_FIBER.get());
        var parts=Equipment.parts(p.getMainHandItem());
        var head=parts.getFirst();
        int before=head.getMaxDamage()-head.getDamageValue();
        boolean crouched=p.isShiftKeyDown();
        // Use the inventory's swap-hands operation. Put back the original offhand
        // stack even when the last patch has been consumed or item use was rejected.
        menu.clicked(source, Inventory.SLOT_OFFHAND, ClickType.SWAP, p);
        try {
            expect(p.getOffhandItem().is(patch) && ItemStack.matches(menu.getSlot(source).getItem(),previous),
                    "field kit not in offhand");
            if (!crouched) p.connection.handlePlayerCommand(new ServerboundPlayerCommandPacket(p,Action.PRESS_SHIFT_KEY));
            var result=p.gameMode.useItem(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND);
            expect(result.consumesAction(),"field patch rejected");
        } finally {
            if (!crouched) p.connection.handlePlayerCommand(new ServerboundPlayerCommandPacket(p,Action.RELEASE_SHIFT_KEY));
            menu.clicked(source, Inventory.SLOT_OFFHAND, ClickType.SWAP, p);
            menu.broadcastChanges();
        }
        var repaired=Equipment.parts(p.getMainHandItem());
        int after=repaired.getFirst().getMaxDamage()-repaired.getFirst().getDamageValue();
        expect(pick(p.getMainHandItem()) && after==Math.max(1,head.getMaxDamage()/5) && after>before
                && ItemStack.matches(parts.get(1),repaired.get(1)) && ItemStack.matches(parts.get(2),repaired.get(2)),
                "wrong field repair result");
        expect(ItemStack.matches(previous,p.getOffhandItem()) && inv.countItem(patch)==kits-1 && menu.getCarried().isEmpty()
                && fiber>=1 && inv.countItem(Materials.PLANT_FIBER.get())==fiber, "offhand, kit or binding loss");
        System.out.println("TAS_MINE_REPAIR elapsed="+(p.level().getGameTime()-start)+" pos="+p.blockPosition()
                +" head="+before+"->"+after+" offhandRestored=true "+supplies(p));
    }

    static String state() {
        return "phase="+phase+" breaking="+mining+" walking="+walking+" direction="+forward+" dug="+dug
                +" moves="+moves+" smelter="+furnace;
    }

    static void interrupt(Minecraft mc) {
        if (mining!=null && !stopping)
            mc.player.connection.send(new ServerboundPlayerActionPacket(ABORT_DESTROY_BLOCK,mining,face));
        mining=walking=null;
        tries=0;
    }

    static boolean tick(Minecraft mc, long start) {
        var p = mc.player;
        var world = mc.level;
        long now = world.getGameTime();
        if (delay-- > 0) return false;
        if (phase == Phase.DONE) return true;
        if (mining != null) {
            dig(mc,now);
            return false;
        }
        if (OpeningMetrics.SAMPLE && phase==Phase.DIG && p.isInWater()) {
            // A new face can release water after the original ray and ground checks.
            // Return along the exposed step before selecting a different heading.
            walking=null;
            var feet=p.blockPosition();
            BlockPos exit=null;
            double nearest=Double.POSITIVE_INFINITY;
            for (var cell:BlockPos.withinManhattan(feet,3,2,3)) {
                if (!world.isLoaded(cell) || !clear(world,cell) || !clear(world,cell.above()) || !safe(world,cell.below())) continue;
                var eye=p.getEyePosition();
                var ray=world.clip(new net.minecraft.world.level.ClipContext(eye,cell.getBottomCenter().add(0,1,0),
                        net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,p));
                if (ray.getType()!=HitResult.Type.MISS) continue;
                double score=cell.distSqr(feet)+(trail.contains(cell)?0:6);
                if (score<nearest) {
                    exit=cell.immutable();
                    nearest=score;
                }
            }
            if (++swimming==1 || swimming%40==0)
                System.out.println("TAS_MINE_WATER feet="+feet+" exit="+exit+" air="+p.getAirSupply()+" ticks="+swimming);
            expect(swimming<120,"flooded mine, no dry exit at "+feet+" "+supplies(p));
            mc.options.keyJump.setDown(true);
            var heading=exit==null ? Vec3.atLowerCornerOf(forward.getOpposite().getNormal())
                    : exit.getBottomCenter().subtract(p.position()).multiply(1,0,1);
            aim(p,p.getEyePosition().add(heading));
            mc.options.keyUp.setDown(heading.horizontalDistance()>.15);
            return false;
        }
        if (swimming>0 && p.onGround()) {
            swimming=tries=0;
            turn();
            delay=3;
            return false;
        }
        if (walking != null) {
            step(mc,now-start);
            return false;
        }
        if (!p.onGround()) {
            expect(++tries<120, "fell while mining");
            return false;
        }
        if (phase==Phase.SMELT) {
            expect(now-litAt<650, "smelting timeout "+supplies(p));
            if (now-litAt<400) { delay=12; return false; }
            submit(mc, MiningOpening::collect);
            delay=10;
            return false;
        }
        if (phase==Phase.SWORD) {
            submit(mc, user -> finish(user,start));
            return false;
        }
        if (!pick(p.getMainHandItem())) {
            expect(p.getInventory().items.stream().anyMatch(MiningOpening::pick), "no usable picks "+supplies(p));
            submit(mc, user -> select(user, MiningOpening::pick));
            delay=5;
            return false;
        }
        if (needsPatch(p)) {
            submit(mc,user -> patch(user,start));
            delay=5;
            return false;
        }
        if (phase==Phase.DIG) advance(mc,now);
        else workspace(mc,now);
        return false;
    }

    private static boolean falling(Level level, BlockPos feet) {
        return !level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(feet).expandTowards(0,4,0)).isEmpty();
    }

    private static void step(Minecraft mc, long elapsed) {
        var p=mc.player;
        var level=mc.level;
        var delta=walking.getBottomCenter().subtract(p.position());
        var head=walking.above();
        // When descending, the player still occupies the higher pair of blocks
        // until the trailing edge of the hitbox has cleared the previous step.
        boolean occluded=!clear(level,walking) || !clear(level,head)
                || p.getBlockY()>walking.getY() && !clear(level,head.above());
        boolean collapse=falling(level,walking);
        if (collapse && ++looseWait<=30) return;
        if (collapse || occluded || !safe(level,walking.below()) || ++tries>24) {
            System.out.println("TAS_MINE_REPLAN pos="+p.position()+" target="+walking+" falling="+collapse
                    +" floor="+level.getBlockState(walking.below())+" feet="+level.getBlockState(walking)
                    +" head="+level.getBlockState(head)+" ceiling="+level.getBlockState(head.above())
                    +" collision="+p.horizontalCollision+" stopped="+tries);
            // Stop pushing into the wall. advance() will re-raycast the new
            // obstruction from the actual position, or choose another heading.
            if (collapse || tries>24 || cuts>=10) turn();
            walking=null;
            tries=looseWait=0;
            delay=3;
            expect(++reroutes<12,"mining step repeatedly obstructed "+supplies(p));
            return;
        }
        if (delta.horizontalDistance()<.21 && p.onGround() && Math.abs(delta.y())<.4) {
            trail.add(walking.immutable());
            walking=null;
            blocked.clear();
            cuts=reroutes=looseWait=tries=0;
            if (++moves%8 == 0) System.out.println("TAS_MINE_PROGRESS elapsed="+elapsed+" pos="+p.blockPosition()
                    +" "+state()+" "+supplies(p));
            delay=3;
        } else {
            aim(p,walking.getBottomCenter().add(0,1,0));
            mc.options.keyUp.setDown(delta.horizontalDistance()>.14);
            mc.options.keyJump.setDown(delta.y()>.5 && p.onGround());
        }
    }

    private static boolean clear(Level level, BlockPos pos) {
        var state=level.getBlockState(pos);
        return state.isAir() || state.getFluidState().isEmpty() && state.canBeReplaced()
                && state.getCollisionShape(level,pos).isEmpty();
    }

    private static boolean safe(Level level, BlockPos pos) {
        var s=level.getBlockState(pos);
        return s.isFaceSturdy(level,pos,Direction.UP) && s.getFluidState().isEmpty()
            && !s.is(Blocks.MAGMA_BLOCK) && !s.is(Blocks.CACTUS) && !s.is(Blocks.CAMPFIRE);
    }

    // When a tunnel opens into an unlit room, cut into an adjacent dry wall
    // from the lip instead of walking into the room. Never inspect a second
    // column through the first. An exposed ore face still has priority.
    private static boolean bypass(Level level, BlockPos here, BlockPos next) {
        if (moves==0 || cuts!=0 || metal!=null || !clear(level,next) || !clear(level,next.above())
                || level.canSeeSky(next) || level.getMaxLocalRawBrightness(next)>7) return false;
        for (var side : new Direction[]{forward.getClockWise(),forward.getCounterClockWise()}) {
            if (blocked.contains(side)) continue;
            var wall=here.relative(side);
            if (!level.isLoaded(wall) || trail.contains(wall) || trail.contains(wall.above())
                    || trail.contains(wall.below())) continue;
            var foot=level.getBlockState(wall);
            var head=level.getBlockState(wall.above());
            if (!foot.isCollisionShapeFullBlock(level,wall) || !head.isCollisionShapeFullBlock(level,wall.above())
                    || foot.hasBlockEntity() || head.hasBlockEntity()
                    || foot.getBlock() instanceof FallingBlock || head.getBlock() instanceof FallingBlock
                    || !foot.getFluidState().isEmpty() || !head.getFluidState().isEmpty()) continue;
            System.out.println("TAS_MINE_BYPASS opening="+next+" turn="+side);
            blocked.add(forward);
            forward=side;
            return true;
        }
        return false;
    }

    private static void advance(Minecraft mc, long now) {
        var p=mc.player;
        var level=mc.level;
        var inv=p.getInventory();
        if (HUNT ? inv.countItem(raw)>=2 : inv.countItem(Items.RAW_COPPER)>=2 || inv.countItem(Items.RAW_IRON)>=2) {
            if (metal==null) {
                boolean iron=inv.countItem(Items.RAW_IRON)>=2;
                metal=iron ? "iron" : "copper";
                raw=iron ? Items.RAW_IRON : Items.RAW_COPPER;
                ingot=iron ? Items.IRON_INGOT : Items.COPPER_INGOT;
                submit(mc, user -> {
                    expect(user.getInventory().countItem(raw)>=2,"missing gathered "+raw);
                    report(user,"RAW_"+metal);
                });
                return;
            }
            if (HUNT ? HuntingOpening.stoneCount(p)>=8 : inv.countItem(Items.COBBLESTONE)>=8) {
                System.out.println("TAS_MINE_WORKSHOP "+p.blockPosition()+" "+supplies(p));
                phase=Phase.WORKBENCH;
                return;
            }
        }
        var here=p.blockPosition();
        if (metal==null) {
            for (Direction side : DIRS) {
                for (int height=1; height>=0; height--) {
                    var visible=here.relative(side).above(height);
                    if (!blocked.contains(side) && ore(level.getBlockState(visible))) {
                        forward=side;
                        beginDig(mc,visible,now);
                        return;
                    }
                }
            }
        }
        // Carve from the head down. Do not stand on, or remove, the floor underfoot.
        var next=here.relative(forward);
        if (!level.isLoaded(next) || cuts>=10) { turn(); return; }
        if (bypass(level,here,next)) return;
        if (falling(level,next.below())) {
            if (++looseWait>30) turn();
            return;
        }
        looseWait=0;
        for (var at : new BlockPos[]{next.above(),next}) {
            if (clear(level,at)) continue;
            var block=level.getBlockState(at);
            if (!block.getFluidState().isEmpty() || block.hasBlockEntity() || block.is(BlockTags.LOGS)
                    || HUNT && (ore(block) || block.is(dev.theancientsouls.ecology.RockDen.BLOCK.get()))) {
                turn();
                return;
            }
            beginDig(mc,at,now);
            return;
        }
        var floor=next.below();
        if (safe(level,floor)) {
            if (HUNT && (ore(level.getBlockState(floor)) || level.getBlockState(floor).is(dev.theancientsouls.ecology.RockDen.BLOCK.get()))) { turn(); return; }
            if (here.getY()>48 || ore(level.getBlockState(floor)) && metal==null) {
                beginDig(mc,floor,now);
                return;
            }
        } else if (!clear(level,floor) || !safe(level,floor.below())) {
            turn();
            return;
        }
        walking = safe(level,floor) ? next : floor;
        tries=0;
    }

    private static void turn() {
        System.out.println("TAS_MINE_TURN avoiding="+forward+" cuts="+cuts+" moves="+moves);
        cuts=looseWait=0;
        blocked.add(forward);
        expect(blocked.size()<4, "no dry tunnel exit");
        do forward=forward.getClockWise(); while (blocked.contains(forward));
    }

    // The background runner deliberately leaves the mouse released. Use the
    // normal start/stop packets for the block the client's own ray actually hits.
    static boolean harvest(Minecraft mc,BlockPos pos,boolean den) {
        var now=mc.level.getGameTime();
        if (mining!=null) {
            dig(mc,now);
            return mining==null;
        }
        var state=mc.level.getBlockState(pos);
        expect(den ? state.is(dev.theancientsouls.ecology.RockDen.BLOCK.get()) : HuntingOpening.stone(state),
                "lost harvest target "+pos);
        beginDig(mc,pos,now);
        return false;
    }

    private static void beginDig(Minecraft mc, BlockPos pos, long now) {
        var p=mc.player;
        var world=mc.level;
        aim(p,HUNT && world.getBlockState(pos).is(dev.theancientsouls.ecology.RockDen.BLOCK.get())
                ? pos.getCenter().add(0,.499,0) : pos.getCenter());
        var hit=p.pick(p.blockInteractionRange(),1,false);
        if (OpeningMetrics.SAMPLE && phase==Phase.DIG && ore(world.getBlockState(pos))
                && hit instanceof BlockHitResult obstruction && !pos.equals(obstruction.getBlockPos())) {
            // The centre ray can hit dirt above a perfectly visible ore face at boot height.
            // Aim just inside the face toward our feet and keep the ordinary reach/ray checks.
            var feet=p.blockPosition();
            var side=Direction.getNearest(feet.getX()-pos.getX(),feet.getY()-pos.getY(),feet.getZ()-pos.getZ());
            aim(p,pos.getCenter().add(Vec3.atLowerCornerOf(side.getNormal()).scale(.499)));
            hit=p.pick(p.blockInteractionRange(),1,false);
        }
        expect(hit instanceof BlockHitResult && hit.getType()==HitResult.Type.BLOCK, "no hit on "+pos);
        var block=(BlockHitResult) hit;
        var at=block.getBlockPos();
        var state=world.getBlockState(at);
        expect((at.equals(pos) || state.canBeReplaced()) && !at.equals(p.blockPosition().below())
                && state.getFluidState().isEmpty() && !state.hasBlockEntity(), "blocked ray "+pos+" by "+state+" at "+at);
        float speed=state.getDestroyProgress(p,world,at);
        expect(speed>0, "cannot break "+state+" with "+p.getMainHandItem());
        if (ore(state)) {
            expect(!HUNT,"hunting route must not mine a metal vein");
            expect(p.getMainHandItem().isCorrectToolForDrops(state), "pick cannot harvest "+state);
            System.out.println("TAS_MINE_VEIN "+state+" at="+at+" "+supplies(p));
        }
        mining=at;
        cuts++;
        original=state;
        face=block.getDirection();
        breakAt=now+(long)Math.ceil(1/speed)+2;
        stopping=false;
        p.connection.send(new ServerboundPlayerActionPacket(START_DESTROY_BLOCK,at,face));
        p.swing(InteractionHand.MAIN_HAND);
    }

    private static void dig(Minecraft mc, long now) {
        var p=mc.player;
        if (!mc.level.getBlockState(mining).is(original.getBlock())) {
            dug++;
            boolean loose=original.getBlock() instanceof FallingBlock
                    || mc.level.getBlockState(mining.above()).getBlock() instanceof FallingBlock;
            delay=ore(original) ? 13 : loose ? 7 : 1;
            mining=null;
            return;
        }
        // An identical sand block may already have settled in the same cell
        // before the client observed air. Retry a real break with a fresh ray.
        if (now>breakAt+24 && original.getBlock() instanceof FallingBlock && phase==Phase.DIG) {
            System.out.println("TAS_MINE_REFILL pos="+mining+" cuts="+cuts);
            mining=null;
            delay=4;
            return;
        }
        if (now>=breakAt && !stopping) {
            p.connection.send(new ServerboundPlayerActionPacket(STOP_DESTROY_BLOCK,mining,face));
            stopping=true;
        }
        expect(now<breakAt+60, "mining did not complete "+original+" "+supplies(p));
        if (++strokes%5==0) p.swing(InteractionHand.MAIN_HAND);
    }

    private static void workspace(Minecraft mc, long now) {
        var p=mc.player;
        var world=mc.level;
        BlockPos cut=null;
        boolean crowded=false;
        boolean ruin=Boolean.getBoolean("tas.ruinOpening");
        for (var side : DIRS) {
            var pos=p.blockPosition().relative(side);
            if (!world.isLoaded(pos)) continue;
            if ((HUNT || ruin) && (ore(world.getBlockState(pos)) || ore(world.getBlockState(pos.above())))) continue;
            if (ruin && (world.getBlockState(pos.below()).hasBlockEntity()
                    || world.getBlockState(pos.below()).is(dev.theancientsouls.travel.Travel.WAYSTONE.get()))) continue;
            if (!safe(world,pos.below()) || world.getBlockState(pos).hasBlockEntity()
                    || !world.getFluidState(pos).isEmpty() || !world.getFluidState(pos.above()).isEmpty()
                    || world.getBlockState(pos).is(Blocks.CRAFTING_TABLE)
                    || world.getBlockState(pos).is(Materials.ASSEMBLY_TABLE.get())) continue;
            if (!clear(world,pos.above()) || !clear(world,pos)) {
                if (cut==null) cut=!clear(world,pos.above()) ? pos.above() : pos;
                continue;
            }
            if (p.getBoundingBox().intersects(new AABB(pos))) {
                crowded=true;
                continue;
            }
            aim(p,pos.getBottomCenter());
            placementTicks=0;
            submit(mc,user -> station(user,pos));
            delay=5;
            return;
        }
        if (crowded) {
            // A hunter or ruin visitor can stop with a shoulder over the last
            // free floor tile. Walk clear before the server placement attempt.
            expect(++placementTicks<75,"cannot clear space for "+phase);
            aim(p,p.blockPosition().getCenter());
            mc.options.keyUp.setDown(p.getDeltaMovement().horizontalDistance()<.02);
            return;
        }
        expect(cut!=null, "no room for "+phase);
        beginDig(mc,cut,now);
    }

    private static void station(ServerPlayer p, BlockPos pos) {
        switch (phase) {
            case WORKBENCH -> {
                select(p,s -> s.is(Items.CRAFTING_TABLE));
                use(p,pos.below());
                expect(p.level().getBlockState(pos).is(Blocks.CRAFTING_TABLE), "workbench placement "+pos);
                use(p,pos);
                expect(p.containerMenu instanceof CraftingMenu, "workbench menu");
                try {
                    if (HUNT) craft(p,HuntingOpening.furnaceRecipe(p));
                    else {
                        var c=Items.COBBLESTONE;
                        craft(p,c,c,c,c,null,c,c,c,c);
                    }
                } finally {
                    p.closeContainer();
                }
                expect(p.getInventory().countItem(Items.FURNACE)==1, "failed to craft furnace");
                report(p,"FURNACE_CRAFT");
                phase=Phase.FURNACE;
            }
            case FURNACE -> {
                select(p,s -> s.is(Items.FURNACE));
                use(p,pos.below());
                expect(p.level().getBlockState(pos).is(Blocks.FURNACE), "furnace placement "+pos);
                furnace=pos;
                use(p,furnace);
                feed(p);
            }
            case ASSEMBLY -> {
                select(p,s -> s.is(Materials.ASSEMBLY_TABLE.get().asItem()));
                use(p,pos.below());
                expect(p.level().getBlockState(pos).is(Materials.ASSEMBLY_TABLE.get()), "assembly table placement "+pos);
                table=pos;
                phase=Phase.SWORD;
            }
            default -> throw new IllegalStateException("unexpected station "+phase);
        }
        p.inventoryMenu.broadcastChanges();
    }

    static void lightRuinFurnace(ServerPlayer p, BlockHitResult hit, Item ore) {
        expect(Boolean.getBoolean("tas.ruinOpening") && phase==Phase.DIG, "unexpected ruin furnace");
        furnace=hit.getBlockPos().immutable();
        expect(p.canInteractWithBlock(furnace,0) && p.level().getBlockState(furnace).is(Blocks.FURNACE),
                "cannot reach ruin furnace "+furnace);
        raw=ore;
        if (raw==Items.RAW_COPPER) {
            metal="copper";
            ingot=Items.COPPER_INGOT;
        } else if (raw==Items.RAW_IRON) {
            metal="iron";
            ingot=Items.IRON_INGOT;
        } else {
            expect(raw==ExploringOpening.frostOre(), "unknown ruin metal "+raw);
            metal="frost_iron";
            ingot=Materials.FROST_IRON_INGOT.get();
        }
        expect(p.getInventory().countItem(ingot)==0,"ruin run already has ingots");
        p.gameMode.useItemOn(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        feed(p);
        p.inventoryMenu.broadcastChanges();
        System.out.println("TAS_RUIN_FURNACE source="+raw+" furnace="+furnace+" "+supplies(p));
    }

    private static void feed(ServerPlayer p) {
        expect(p.containerMenu instanceof FurnaceMenu, "furnace menu");
        try {
            if (HUNT) expect(raw==HuntingOpening.shell() && HuntingOpening.ready(p)
                    && p.getInventory().countItem(ingot)==0, "invalid source of copper");
            deposit(p,raw,0,2);
            if (Boolean.getBoolean("tas.ruinOpening")) deposit(p,Items.CHARCOAL,1,1);
            else deposit(p,Items.STICK,1,4);
        } finally {
            p.closeContainer();
        }
        litAt=p.level().getGameTime();
        report(p,"FURNACE_START");
        phase=Phase.SMELT;
    }

    private static void deposit(ServerPlayer p, Item item, int destination, int amount) {
        var menu=p.containerMenu;
        int before=p.getInventory().countItem(item);
        expect(before>=amount && menu.getCarried().isEmpty() && !menu.getSlot(destination).hasItem(),
                "unexpected furnace inventory for "+item);
        // Loot, hunted shells and fuel can occupy several ordinary inventory stacks.
        for (int left=amount;left>0;) {
            int index=slot(p,s -> s.is(item));
            int source=index<9 ? index+30 : index-6;
            var from=menu.getSlot(source).getItem();
            expect(from.is(item), "wrong furnace source "+source);
            int count=Math.min(left,from.getCount());
            menu.clicked(source,0,ClickType.PICKUP,p);
            for (int i=0;i<count;i++) menu.clicked(destination,1,ClickType.PICKUP,p);
            if (!menu.getCarried().isEmpty()) menu.clicked(source,0,ClickType.PICKUP,p);
            left-=count;
        }
        var inserted=menu.getSlot(destination).getItem();
        expect(menu.getCarried().isEmpty() && inserted.is(item) && inserted.getCount()==amount
                && p.getInventory().countItem(item)==before-amount,
                "furnace rejected "+item);
    }

    private static void collect(ServerPlayer p) {
        var entity=p.level().getBlockEntity(furnace);
        expect(entity instanceof FurnaceBlockEntity,"furnace destroyed");
        var block=(FurnaceBlockEntity)entity;
        if (block.getItem(2).getCount()<2) return;
        expect(block.getItem(2).is(ingot), "unexpected furnace output "+block.getItem(2));
        use(p,furnace);
        expect(p.containerMenu instanceof FurnaceMenu,"cannot reopen furnace");
        try {
            p.containerMenu.clicked(2,0,ClickType.QUICK_MOVE,p);
        } finally {
            p.closeContainer();
        }
        expect(p.getInventory().countItem(ingot)>=2,"missing ingots");
        report(p,"SMELTED_"+metal);
        System.out.println("TAS_MINE_SMELTED "+metal+" furnace="+furnace+" smeltTicks="+(p.level().getGameTime()-litAt));
        if (OpeningMetrics.SAMPLE) {
            System.out.println("TAS_OPEN_SAMPLE_OK ingots=2 metal="+metal);
            phase=Phase.DONE;
            delay=0;
        } else phase=Phase.ASSEMBLY;
    }

    private static void finish(ServerPlayer p, long start) {
        craft(p,ingot,null,ingot);
        selectHead(p,metal+"_sword_blade");
        var blade=p.getMainHandItem().getItem();
        report(p,"BLADE_"+metal);
        AssemblyFixture.assembleSelected(p,table);
        var sword=p.getMainHandItem();
        var parts=Equipment.parts(sword);
        expect(parts.size()==4 && parts.getFirst().is(blade) && Equipment.isGuard(parts.get(3))
                && Equipment.skills(sword).contains("attack") && !Equipment.broken(sword), "metal assembly failed "+sword);
        report(p,"SWORD_"+metal);
        String route=Boolean.getBoolean("tas.ruinOpening") ? "exploration=" : HUNT ? "hunting=" : "mining=";
        System.out.println("TAS_OPEN_OK "+route+metal+" elapsed="+(p.level().getGameTime()-start)
            +" level="+Equipment.level(sword)+" skillGap="+Equipment.skillGap(p,sword)
            +" water="+Survival.water(p)+" temperature="+PlayerState.vitals(p).getFloat("temperature")
            +" "+state()+" "+supplies(p));
        phase=Phase.DONE;
    }
}
