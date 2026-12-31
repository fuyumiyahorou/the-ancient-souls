package dev.theancientsouls.abyss.gate;

import dev.theancientsouls.core.PlayerState;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Public contracts between the overworld frame, the per-city build and the two independent fights. */
@EventBusSubscriber(modid=MOD_ID)
public final class AbyssGates {
    public static final ResourceKey<Level> ABYSS=ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"abyss"));
    static final String HOME=MOD_ID+":abyss_city";
    static final String READY=MOD_ID+":abyss_arrival";

    public record Door(BlockPos anchor,Direction front,int hero) {
        public Door { anchor=anchor.immutable(); }
        boolean valid() {
            return front!=null && front.getAxis().isHorizontal() && hero>=0 && hero<8 && Level.isInSpawnableBounds(anchor);
        }
        public BlockPos socket(int slot) { return anchor.relative(front.getCounterClockWise(),(slot-1)*3); }
        int slot(BlockPos clicked) {
            for (int i=0;i<3;i++) if (socket(i).equals(clicked)) return i;
            return -1;
        }
    }

    @FunctionalInterface public interface Doors { Door find(ServerLevel level,BlockPos clicked); }
    @FunctionalInterface public interface Scene { void build(ServerLevel level,BlockPos origin,int hero,ChunkPos chunk); }
    @FunctionalInterface public interface Heroes { Mob create(ServerLevel level,BlockPos feet,int hero); }
    @FunctionalInterface public interface Fragment { Mob create(ServerLevel level,BlockPos feet); }
    @FunctionalInterface public interface Rewards { void grant(Mob boss,int kind,List<ServerPlayer> players); }

    static Doors doors;
    static Scene scene;
    static Heroes heroes;
    static Fragment fragment;
    static Rewards heroRewards,fragmentRewards;

    private AbyssGates() {}
    public static void bindDoors(Doors resolver) { doors=Objects.requireNonNull(resolver); }
    public static void bindScene(Scene builder) { scene=Objects.requireNonNull(builder); }
    public static void bindHeroes(Heroes factory) { heroes=Objects.requireNonNull(factory); }
    public static void bindFragment(Fragment factory) { fragment=Objects.requireNonNull(factory); }
    public static void bindHeroRewards(Rewards rewards) { heroRewards=Objects.requireNonNull(rewards); }
    public static void bindFragmentRewards(Rewards rewards) { fragmentRewards=Objects.requireNonNull(rewards); }

    public static void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(GateFrame::click);
        NeoForge.EVENT_BUS.addListener(GateFrame::invite);
        NeoForge.EVENT_BUS.addListener(AbyssGates::tick);
    }

    static Component text(String name,Object... values) {
        return Component.translatable("abyss."+MOD_ID+".gate."+name,values);
    }

    static boolean player(ServerPlayer p) {
        return p!=null && !(p instanceof FakePlayer) && !p.isSpectator() && p.isAlive() && !p.isRemoved()
                && !p.hasDisconnected() && p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())==p;
    }

    static GateData.City home(GateData data,ServerPlayer p) {
        var state=PlayerState.permanent(p);
        return state.contains(HOME,net.minecraft.nbt.Tag.TAG_LONG)?data.cities.get(state.getLong(HOME)):null;
    }

    // Before guest lists, a player who logged out inside retained only the personal return anchor.
    // Record that proof before even a forced exit (e.g. after a border change) clears HOME.
    static boolean resident(GateData data,ServerPlayer p,GateData.City city) {
        if (city.guests.contains(p.getUUID())) return true;
        var pos=p.blockPosition();
        if (!city.legacy || !city.ready() || !player(p) || p.level().dimension()!=ABYSS
                || !p.serverLevel().isInWorldBounds(pos) || home(data,p)!=city
                || data.at(pos)!=city || !city.inside(pos)) return false;
        data.admit(city,p.getUUID(),true);
        return true;
    }

    /** Keep recovery possible after the border shrinks or a fight resets. Does not authorize entry. */
    public static Optional<BlockPos> cityAnchor(ServerLevel abyss,BlockPos position) {
        if (abyss.dimension()!=ABYSS || !abyss.getServer().isSameThread()) return Optional.empty();
        var city=GateData.get(abyss.getServer()).at(position);
        return city!=null && city.ready() && city.footprint(position)?Optional.of(city.door.anchor()):Optional.empty();
    }

    public static Optional<BlockPos> homeCenter(ServerPlayer p) {
        var level=p.serverLevel();
        if (level.dimension()!=ABYSS || !level.getServer().isSameThread()) return Optional.empty();
        var city=home(GateData.get(level.getServer()),p);
        return city!=null && city.ready()?Optional.of(city.origin):Optional.empty();
    }

    public static boolean reachable(ServerLevel abyss,BlockPos position) {
        if (abyss.dimension()!=ABYSS || !abyss.getServer().isSameThread()) return false;
        var city=GateData.get(abyss.getServer()).at(position);
        return city!=null && city.ready() && city.inside(position) && city.fits(abyss)
                && abyss.isInWorldBounds(position) && abyss.isInWorldBounds(position.above());
    }

    /** Active combatants include reinforcements who have not yet landed a hit. */
    public static boolean engaged(Mob boss,ServerPlayer player) {
        if (!(boss.level() instanceof ServerLevel level) || level.dimension()!=ABYSS) return false;
        var data=GateData.get(level.getServer());
        var fight=Encounter.of(data,boss);
        return fight!=null && fight.engaged(data,player);
    }

    public static boolean admitted(ServerPlayer p,BlockPos overworldAnchor) {
        var city=GateData.get(p.serverLevel().getServer()).cities.get(overworldAnchor.asLong());
        return city!=null && city.guests.contains(p.getUUID());
    }

    public static boolean mayEnter(ServerPlayer p,BlockPos overworldAnchor) {
        var data=GateData.get(p.serverLevel().getServer());
        return permitted(data,p,data.cities.get(overworldAnchor.asLong()));
    }

    static boolean permitted(GateData data,ServerPlayer p,GateData.City city) {
        if (city==null || !city.open() || !player(p) || data.cities.get(city.key())!=city) return false;
        if (city.guests.contains(p.getUUID()) || home(data,p)==city
                || dev.theancientsouls.remains.Remains.hasAbyssGrave(p,city.origin)) return true;
        return city.legacy && dev.theancientsouls.remains.Remains.visitedAbyssSite(p,city.origin);
    }

    public static boolean visited(ServerLevel level) { return GateData.get(level.getServer()).visited; }

    private static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        var abyss=server.getLevel(ABYSS);
        if (abyss==null) return;
        var data=GateData.get(server);
        for (var p:List.copyOf(server.getPlayerList().getPlayers())) {
            if (!player(p)) continue;
            if (p.level()==abyss) Passage.inside(data,p);
            else if (p.level()==server.overworld()) GateFrame.approach(data,p);
        }
        Passage.pump(server,data);
        Encounter.tick(data,abyss);
    }

    @SubscribeEvent
    public static void dimension(EntityTravelToDimensionEvent event) {
        var actor=event.getEntity();
        if (!(actor.level() instanceof ServerLevel level)) return;
        if (actor instanceof ServerPlayer p && event.getDimension()==ABYSS && level.dimension()!=ABYSS && !p.isSpectator()) {
            var trip=GateData.get(level.getServer()).trips.get(p.getUUID());
            if (trip==null || !trip.entering || !trip.committing) event.setCanceled(true);
        } else if (actor instanceof Mob && (level.dimension()==ABYSS || event.getDimension()==ABYSS))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void blink(EntityTeleportEvent event) {
        if (!(event instanceof EntityTeleportEvent.ChorusFruit || event instanceof EntityTeleportEvent.EnderPearl)
                || !(event.getEntity() instanceof ServerPlayer p) || p.level().dimension()!=ABYSS || p.isSpectator()) return;
        var city=home(GateData.get(p.serverLevel().getServer()),p);
        if (city==null || !city.inside(BlockPos.containing(event.getTarget()))) event.setCanceled(true);
    }

    // Buckets write fluid directly and never reach EntityPlaceEvent. Protect both the landing and
    // the two battle floors from lava, fire and explosions without cancelling combat damage.
    private static boolean protectedArea(PlayerInteractEvent event) {
        return event.getEntity() instanceof ServerPlayer p && p.level().dimension()==ABYSS && !p.isCreative();
    }

    @SubscribeEvent
    public static void bucket(PlayerInteractEvent.RightClickItem event) {
        if (protectedArea(event) && event.getItemStack().getItem() instanceof BucketItem) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (!protectedArea(event)) return;
        var p=(ServerPlayer)event.getEntity();
        var data=GateData.get(p.serverLevel().getServer());
        var city=home(data,p);
        var item=event.getItemStack();
        if (city==null || !city.inside(event.getPos()) || item.getItem() instanceof BucketItem
                || item.is(Items.FIRE_CHARGE) || item.is(Items.FLINT_AND_STEEL)) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        } else HeroAltar.click(event,data,p,city);
    }

    @SubscribeEvent
    public static void blast(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==ABYSS)
            event.getAffectedBlocks().clear();
    }

    @SubscribeEvent
    public static void protect(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==ABYSS
                && !event.getPlayer().isCreative()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void build(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==ABYSS
                && event.getEntity() instanceof ServerPlayer p && !p.isCreative()) event.setCanceled(true);
    }
}
