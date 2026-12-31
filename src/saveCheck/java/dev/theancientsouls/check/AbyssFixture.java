package dev.theancientsouls.check;

import dev.theancientsouls.abyss.city.AncientCities;
import dev.theancientsouls.abyss.gate.AbyssGates;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.travel.Travel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Runs on the integrated server only after the harness has checked the disposable save label. */
public final class AbyssFixture {
    private static final String KEY=MOD_ID+":abyss_check";
    static final String[] HEROES={"ironwall_general","pale_priest","siegebreaker","last_monarch",
            "oathbound_knight","star_chaser","faceless_hero","grave_keeper"};
    private static final RandomSource SAMPLE=RandomSource.create(91711L);
    private static int step,wait,attempts;
    private static City first,other;
    private static double points;
    private static int kinds;
    private static UUID failedAttempt;

    private AbyssFixture() {}
    private static void require(boolean condition,String failure) {
        if (!condition) throw new IllegalStateException("abyss step "+step+" "+failure);
    }
    private static ResourceLocation id(String key) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,key); }
    private static void next(int n) { step=n; wait=0; }
    private static void unchanged(ServerLevel level) {
        require(WorldPressure.adventurePoints(level)==points && WorldPressure.bossCount(level)==kinds,
                "abyss advanced outside progression");
    }

    // Public SavedData snapshot only. The actual gate is the sole writer, including first discovery.
    // visited() installs the production factory before the cache lookup. A miss must fail the fixture.
    private static final SavedData.Factory<SavedData> READ_ONLY=new SavedData.Factory<>(
            ()->{ throw new IllegalStateException("uninitialised abyss store"); },
            (tag,registries)->{ throw new IllegalStateException("gate store missing from cache"); });

    private static CompoundTag history(ServerLevel home,long anchor) {
        AbyssGates.visited(home);
        SavedData state=home.getDataStorage().get(READ_ONLY,MOD_ID+"_abyss_gates");
        require(state!=null,"missing gate store");
        var cities=state.save(new CompoundTag(),home.registryAccess()).getList("Cities",Tag.TAG_COMPOUND);
        for (int i=0;i<cities.size();i++) {
            var tag=cities.getCompound(i);
            if (tag.getLong("Anchor")==anchor) return tag;
        }
        return new CompoundTag();
    }

    static City restore(ServerLevel home,long anchor) {
        var tag=history(home,anchor);
        require(tag.contains("Region",Tag.TAG_LONG),"missing city after restart");
        return new City(home,new AbyssGates.Door(BlockPos.of(anchor),
                Direction.from2DDataValue(tag.getInt("Front")),tag.getInt("Hero")));
    }

    static final class City {
        final ServerLevel home;
        final AbyssGates.Door door;
        BlockPos origin;
        int sealIndex, beforeMask;
        ItemStack previousHand;
        City(ServerLevel home,AbyssGates.Door door) { this.home=home; this.door=door; }
        long key() { return door.anchor().asLong(); }
        long number() { return history(home,key()).getLong("Region"); }
        int mask() { return history(home,key()).getInt("Seals"); }
        int won() { return history(home,key()).getInt("Won"); }
        boolean open() { return mask()==7; }
        boolean ready() { return open() && history(home,key()).getLong("Prepared")==((1L<<55)-1); }
        BlockPos entry() { return origin.north(64); }
        BlockPos exit() { return origin.north(70); }
        BlockPos arena() { return won()==0?origin.north(16):origin.south(48); }
    }

    // Inspect registered placement and biome first. Only materialise a candidate after both checks.
    static City find(ServerLevel home,int excludeHero) {
        var holder=home.registryAccess().registryOrThrow(Registries.STRUCTURE).getHolderOrThrow(BuiltinStructures.ANCIENT_CITY);
        var source=home.getChunkSource();
        var state=source.getGeneratorState();
        var spread=(RandomSpreadStructurePlacement)state.getPlacementsForStructure(holder).getFirst();
        for (int i=0;i<40;i++) {
            require(++attempts<=12000,"no pair of distinct natural ancient cities");
            int x=(SAMPLE.nextInt(160)-80)*spread.spacing(),z=(SAMPLE.nextInt(160)-80)*spread.spacing();
            var pos=spread.getPotentialStructureChunk(home.getSeed(),x,z);
            if (!spread.isStructureChunk(state,pos.x,pos.z) || !holder.value().biomes().contains(
                    home.getUncachedNoiseBiome(pos.getMiddleBlockX()>>2,-11,pos.getMiddleBlockZ()>>2))) continue;
            var chunk=home.getChunk(pos.x,pos.z,ChunkStatus.STRUCTURE_STARTS);
            var start=chunk.getStartForStructure(holder.value());
            if (start==null || !start.isValid() || !(start.getPieces().getFirst() instanceof PoolElementStructurePiece root)) continue;
            var anchor=root.getPosition().offset(new BlockPos(13,17,20).rotate(root.getRotation()));
            home.getChunkAt(anchor);
            var door=AncientCities.door(home,anchor);
            if (door==null || door.hero()==excludeHero) continue;
            home.getChunkAt(anchor.relative(door.front()));
            if (!Travel.clear(home,anchor.relative(door.front()))) continue;
            System.out.println("TAS_ABYSS_CITY anchor="+anchor+" hero="+door.hero()+" candidates="+attempts);
            return new City(home,door);
        }
        return null;
    }

    static void position(ServerPlayer p,BlockPos feet) {
        p.teleportTo(feet.getX()+.5,feet.getY(),feet.getZ()+.5);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance=0;
        require(p.blockPosition().equals(feet),"teleport to "+feet+" landed at "+p.position());
    }

    static void stand(ServerPlayer player,City city) {
        var level=player.serverLevel();
        require(level.dimension()==Level.OVERWORLD,"expected overworld");
        var door=city.door;
        for (int i=0;i<3;i++) level.getChunkAt(door.socket(i));
        var feet=door.anchor().relative(door.front());
        level.getChunkAt(feet);
        require(Travel.clear(level,feet) && door.equals(AncientCities.door(level,door.anchor())),"changed natural gate");
        if (!player.blockPosition().equals(feet)) position(player,feet);
    }

    private static BlockHitResult target(ServerPlayer p,City city,BlockPos at) {
        var level=p.serverLevel();
        var front=city.door.front();
        var sill=at.atY(city.door.anchor().getY());
        // Try the lip and both sides of the sill before clearing any natural sculk.
        for (var feet:new BlockPos[]{sill.relative(front),sill.relative(front.getOpposite()),sill.above(),
                sill.above().relative(front.getClockWise()),sill.above().relative(front.getCounterClockWise()),
                city.door.anchor().relative(front),city.door.anchor().above()}) {
            level.getChunkAt(feet);
            if (!Travel.clear(level,feet)) continue;
            var eyes=Vec3.atBottomCenterOf(feet).add(0,p.getEyeHeight(),0);
            var ray=level.clip(new ClipContext(eyes,Vec3.atCenterOf(sill),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
            if (ray.getType()!=HitResult.Type.BLOCK || !ray.getBlockPos().equals(at)) continue;
            position(p,feet);
            if (p.canInteractWithBlock(at,0)) return ray;
        }
        return null;
    }

    private static void clearVein(ServerPlayer p,City city,BlockPos at) {
        if (!p.serverLevel().getBlockState(at).is(Blocks.SCULK_VEIN)) return;
        require(target(p,city,at)!=null && p.gameMode.destroyBlock(at),"could not clear sculk vein "+at);
    }

    // A cold gate keeps a reference to the actual held seal until all three sites load.
    // Wait at the socket without moving the player or issuing another click.
    static boolean insert(ServerPlayer p,City city,int... slots) {
        while (city.sealIndex<slots.length) {
            int slot=slots[city.sealIndex];
            if (city.previousHand==null) {
                if (city.sealIndex==0) stand(p,city);
                // Teleporting between distant natural cities may load the sill before the
                // server can validate a return landing. Wait for the same conditions as a walking player.
                var level=p.serverLevel();
                if (!level.isPositionEntityTicking(city.door.anchor())
                        || !level.isPositionEntityTicking(city.door.socket(slot))) return false;
                click(p,city,slot);
            }
            int after=city.mask();
            if (after==city.beforeMask && !p.getMainHandItem().isEmpty()) return false;
            require(p.getMainHandItem().isEmpty() && after==(city.beforeMask | (1<<slot)),
                    "seal payment mismatch slot="+slot+" mask="+city.beforeMask+"->"+after);
            p.setItemInHand(InteractionHand.MAIN_HAND,city.previousHand);
            city.previousHand=null;
            city.sealIndex++;
            System.out.println("TAS_ABYSS_SEAL anchor="+city.door.anchor()+" slot="+slot+" mask="+after);
        }
        city.sealIndex=0;
        return true;
    }

    private static void click(ServerPlayer p,City city,int slot) {
        var level=p.serverLevel();
        var at=city.door.socket(slot);
        // A natural city anchor may lie on a chunk corner. Check both sides at click time.
        level.getChunkAt(city.door.anchor());
        level.getChunkAt(at);
        require(city.door.equals(AncientCities.door(level,at)),"unresolved socket "+at+" on "+city.door);
        var hit=target(p,city,at);
        if (hit==null) {
            clearVein(p,city,at.above());
            hit=target(p,city,at);
        }
        require(hit!=null,"blocked socket "+at+" below "+level.getBlockState(at.above()));
        int before=city.mask();
        require((before & (1<<slot))==0,"slot "+slot+" already filled");
        var stack=new ItemStack(SoulSeals.forDimension(slot==0?Level.OVERWORLD:slot==1?Level.NETHER:Level.END));
        city.beforeMask=before;
        city.previousHand=p.getMainHandItem();
        p.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var result=p.gameMode.useItemOn(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        System.out.println("TAS_ABYSS_CLICK anchor="+city.door.anchor()+" slot="+slot+" at="+p.position()+" result="+result);
        require(result.consumesAction(),"slot "+slot+" at "+at+" from "+p.position()+" result="+result);
    }

    static void enter(ServerPlayer p,City city) {
        clearVein(p,city,city.door.anchor().above());
        require(city.open() && Travel.clear(p.serverLevel(),city.door.anchor().above()),"blocked sill");
        position(p,city.door.anchor().above());
    }

    static boolean arrived(ServerPlayer p,City city) {
        if (p.level().dimension()!=AbyssGates.ABYSS) return false;
        if (city.origin==null) city.origin=p.blockPosition().south(64);
        require(AbyssGates.visited(p.serverLevel()) && PlayerState.permanent(p).getLong(MOD_ID+":abyss_city")==city.key()
                && city.ready() && city.origin.getY()==80 && (city.origin.getX()&15)==8 && (city.origin.getZ()&15)==8
                && p.blockPosition().distSqr(city.entry())<16,"wrong source or landing");
        return true;
    }

    static boolean returned(ServerPlayer p,City city) {
        if (p.level().dimension()!=Level.OVERWORLD) return false;
        require(p.isAlive() && p.blockPosition().distSqr(city.door.anchor())<15*15
                && Travel.clear(p.serverLevel(),p.blockPosition()),"unsafe return");
        return true;
    }

    static void approach(ServerPlayer p,City city) {
        var at=city.arena().north(5);
        p.serverLevel().getChunkAt(at);
        require(Travel.clear(p.serverLevel(),at),"unsafe arena floor "+at);
        position(p,at);
    }

    static Mob boss(ServerPlayer p,City city) {
        var candidates=p.serverLevel().getEntitiesOfClass(Mob.class,new AABB(city.arena()).inflate(40),
                m->m.isAlive() && m.getPersistentData().contains(MOD_ID+":abyss_attempt",Tag.TAG_LONG)
                        && m.getPersistentData().getLong(MOD_ID+":abyss_attempt")==city.key());
        if (candidates.isEmpty()) return null;
        require(candidates.size()==1,"duplicate active boss");
        var mob=candidates.getFirst();
        String type=city.won()==0?HEROES[city.door.hero()]:"soul_fragment";
        require(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).equals(id(type))
                && AbyssGates.engaged(mob,p) && mob.isAlive(),"wrong boss "+mob.getType());
        var growth=mob.getAttribute(Attributes.MAX_HEALTH).getModifier(id("pressure_health"));
        double fraction=Math.floor(Math.clamp(WorldPressure.points(p.serverLevel()),0,100)*10)/1000;
        double bonus=growth==null?0:growth.amount();
        require(Math.abs(bonus-fraction*fraction)<1e-8,"pressure did not scale "+type);
        System.out.println("TAS_ABYSS_BOSS city="+city.number()+" type="+type+" hp="+mob.getMaxHealth()+" growth="+bonus);
        return mob;
    }

    private static void kill(ServerPlayer p,Mob mob,City city) {
        int stage=city.won();
        require(mob.hurt(p.damageSources().playerAttack(p),20000) && city.won()==stage+1,"no confirmed victory");
        unchanged(p.serverLevel());
    }

    static void prizes(ServerPlayer p) {
        var items=p.getInventory().items;
        var prism=BuiltInRegistries.ITEM.get(id("soul_prism"));
        var book=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,id("last_chord")));
        require(items.stream().filter(s->s.is(prism)).mapToInt(ItemStack::getCount).sum()==2,"prism count");
        require(items.stream().filter(s->s.is(Items.ENCHANTED_BOOK)
                && EnchantmentHelper.getEnchantmentsForCrafting(s).getLevel(book)==1).count()==1,"last chord count");
        var advancement=p.serverLevel().getServer().getAdvancements().get(id("abyss/fragment"));
        require(advancement!=null && p.getAdvancements().getOrStartProgress(advancement).isDone(),"missing finale");
    }

    public static boolean tick(ServerPlayer p,boolean reopen) {
        var server=p.serverLevel().getServer();
        var home=server.overworld();
        var saved=PlayerState.permanent(p);
        require(p.isAlive() && ++wait<1800,"timeout in "+p.level().dimension()+" at "+p.blockPosition());
        switch (step) {
            case 0 -> {
                require(server.getLevel(AbyssGates.ABYSS)!=null && server.getLevel(Level.END)!=null
                        && server.getLevel(Level.NETHER)!=null && p.level()==home,"missing fourth dimension");
                server.setDifficulty(Difficulty.NORMAL,true);
                p.setGameMode(GameType.SURVIVAL);
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,24000,4,false,false));
                points=WorldPressure.adventurePoints(home);
                kinds=WorldPressure.bossCount(home);
                if (!reopen) {
                    require(!AbyssGates.visited(home),"fresh city already visited");
                    next(1);
                } else {
                    var tag=saved.getCompound(KEY);
                    first=restore(home,tag.getLong("A"));
                    if (tag.contains("Origin",Tag.TAG_LONG)) first.origin=BlockPos.of(tag.getLong("Origin"));
                    other=restore(home,tag.getLong("B"));
                    require(first!=null && other!=null && first.ready() && first.won()==1 && other.won()==0
                            && other.mask()==1 && AbyssGates.visited(home) && first.door.hero()==tag.getInt("FirstHero")
                            && other.door.hero()==tag.getInt("SecondHero") && first.door.hero()!=other.door.hero()
                            && points==tag.getDouble("Points") && kinds==tag.getInt("Kinds"),"lost city history");
                    failedAttempt=tag.getUUID("Attempt");
                    next(4);
                }
            }
            case 1 -> {
                first=find(home,-1);
                if (first!=null) next(2);
            }
            case 2 -> {
                other=find(home,first.door.hero());
                if (other==null) return false;
                require(first.key()!=other.key(),"shared city");
                stand(p,other);
                next(3);
            }
            case 3 -> {
                if (!insert(p,other,0)) return false;
                require(other.mask()==1 && first.mask()==0,"seal leaked to another city");
                next(4);
            }
            case 4 -> {
                if (reopen) stand(p,first);
                else if (!insert(p,first,2,0,1)) return false;
                require(first.number()!=other.number(),"shared region");
                enter(p,first);
                next(5);
            }
            case 5 -> {
                if (!arrived(p,first)) return false;
                unchanged(home);
                approach(p,first);
                next(reopen?7:6);
            }
            case 6 -> {
                var hero=boss(p,first);
                if (hero==null) return false;
                kill(p,hero,first);
                approach(p,first);
                next(7);
            }
            case 7 -> {
                var fragment=boss(p,first);
                if (fragment==null) return false;
                require(fragment.getHealth()==fragment.getMaxHealth(),"retry not at full health");
                if (!reopen) {
                    failedAttempt=fragment.getUUID();
                    require(fragment.hurt(p.damageSources().playerAttack(p),18)
                            && fragment.getHealth()<fragment.getMaxHealth(),"fragment not damaged");
                    position(p,first.entry());
                } else {
                    require(!failedAttempt.equals(fragment.getUUID()),"abandoned fragment resumed");
                    kill(p,fragment,first);
                    prizes(p);
                }
                next(8);
            }
            case 8 -> {
                if (!reopen && p.serverLevel().getEntity(failedAttempt)!=null) return false;
                position(p,first.exit());
                next(9);
            }
            case 9 -> {
                if (!returned(p,first)) return false;
                unchanged(home);
                require(other.mask()==1 && other.won()==0 && first.won()==(reopen?2:1),"history crossed cities");
                if (!reopen) {
                    var tag=new CompoundTag();
                    tag.putLong("A",first.key());
                    tag.putLong("Origin",first.origin.asLong());
                    tag.putLong("B",other.key());
                    tag.putInt("FirstHero",first.door.hero());
                    tag.putInt("SecondHero",other.door.hero());
                    tag.putUUID("Attempt",failedAttempt);
                    tag.putDouble("Points",points);
                    tag.putInt("Kinds",kinds);
                    saved.put(KEY,tag);
                    System.out.println("TAS_ABYSS_NEW_OK first=1 other_seals=1 retry_full_requested=true return=overworld");
                    return true;
                }
                // One controlled external contribution proves that pressure still flows into a later city.
                require(WorldPressure.record(home,"boss","tas_save_check:outside_abyss",5),"outside pressure fixture");
                require(WorldPressure.adventurePoints(home)>points,"outside contribution missing");
                points=WorldPressure.adventurePoints(home);
                kinds=WorldPressure.bossCount(home);
                stand(p,other);
                next(10);
            }
            case 10 -> {
                if (p.getPersistentData().getLong(MOD_ID+":abyss_arrival")>home.getGameTime()) return false;
                if (!insert(p,other,1,2)) return false;
                enter(p,other);
                next(11);
            }
            case 11 -> {
                if (!arrived(p,other)) return false;
                require(first.won()==2 && other.won()==0 && first.origin.distSqr(other.origin)>=512*512,"restarted completed city");
                approach(p,other);
                next(12);
            }
            case 12 -> {
                var hero=boss(p,other);
                if (hero==null) return false;
                require(hero.getAttribute(Attributes.MAX_HEALTH).getModifier(id("pressure_health"))!=null,"no pressure bonus");
                kill(p,hero,other);
                position(p,other.exit());
                next(13);
            }
            case 13 -> {
                if (!returned(p,other)) return false;
                unchanged(home);
                prizes(p);
                require(first.won()==2 && other.won()==1,"duplicate challenge");
                p.removeEffect(MobEffects.DAMAGE_RESISTANCE);
                System.out.println("TAS_ABYSS_REOPEN_OK cities=2 first=2 other=1 final_prisms=2 book=1 growth=oneway return=overworld");
                return true;
            }
            default -> throw new IllegalStateException("bad abyss verification step");
        }
        return false;
    }
}
