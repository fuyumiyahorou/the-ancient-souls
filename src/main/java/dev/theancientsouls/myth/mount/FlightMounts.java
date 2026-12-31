package dev.theancientsouls.myth.mount;

import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import net.neoforged.neoforge.registries.DeferredRegister;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class FlightMounts {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    static final String[] SPECIES={"redcrag_drake","frostcrown_drake","thunderwing_drake","griffin","pegasus"};
    private static final Supplier<EntityType<FlightMount>> FIRE=type(0,3.8f,3.55f,2.92f);
    private static final Supplier<EntityType<FlightMount>> ICE=type(1,3.8f,3.55f,2.92f);
    private static final Supplier<EntityType<FlightMount>> STORM=type(2,3.8f,3.55f,2.92f);
    public static final Supplier<EntityType<FlightMount>> GRIFFIN=type(3,1.55f,1.86f,1.62f);
    public static final Supplier<EntityType<FlightMount>> PEGASUS=type(4,1.42f,1.92f,1.68f);

    private FlightMounts() {}

    private static Supplier<EntityType<FlightMount>> type(int species,float width,float height,float eyes) {
        String key=(species<3?"tamed_":"")+SPECIES[species];
        return TYPES.register(key,id->{
            var builder=EntityType.Builder.<FlightMount>of((type,level)->new FlightMount(type,level,species),
                    MobCategory.CREATURE).sized(width,height).eyeHeight(eyes).clientTrackingRange(10).updateInterval(1);
            if (species==0) builder.fireImmune();
            return builder.build(id.toString());
        });
    }

    public static EntityType<FlightMount> dragon(int element) {
        return switch(element) {
            case 0 -> FIRE.get();
            case 1 -> ICE.get();
            case 2 -> STORM.get();
            default -> throw new IllegalArgumentException("Not an incubatable species: "+element);
        };
    }

    /** The egg owns placement and the one-shot transaction. Never inserts into the level. */
    public static FlightMount hatch(ServerLevel level,int element,UUID owner) {
        var baby=java.util.Objects.requireNonNull(dragon(element).create(level));
        baby.bind(java.util.Objects.requireNonNull(owner));
        baby.setBaby(true);
        return baby;
    }

    public static FlightMount hatch(ServerLevel level,String species,UUID owner) {
        for (int i=0;i<3;i++) if (SPECIES[i].equals(species)) return hatch(level,i,owner);
        throw new IllegalArgumentException("Not an incubatable species: "+species);
    }

    static Component text(String key,Object... args) {
        return Component.translatable("mount."+MOD_ID+"."+key,args);
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener(FlightMounts::attributes);
        bus.addListener(FlightMounts::spawns);
        bus.addListener(FlightMounts::network);
    }

    static int health(int species) { return switch(species) {
        case 0 -> 80; case 1 -> 88; case 2 -> 72; case 3 -> 42; default -> 36;
    }; }
    static int armor(int species) { return switch(species) {
        case 0 -> 6; case 1 -> 8; case 2 -> 5; case 3 -> 4; default -> 2;
    }; }

    private static void attributes(EntityAttributeCreationEvent e) {
        for (int i=0;i<5;i++) e.put(i<3?dragon(i):i==3?GRIFFIN.get():PEGASUS.get(),
                Mob.createMobAttributes().add(Attributes.MAX_HEALTH,health(i)).add(Attributes.ARMOR,armor(i))
                        .add(Attributes.ATTACK_DAMAGE,i<3?9:2).add(Attributes.STEP_HEIGHT,1.1)
                        .add(Attributes.MOVEMENT_SPEED,i<3?.25:.29).add(Attributes.FOLLOW_RANGE,24)
                        .add(Attributes.KNOCKBACK_RESISTANCE,i<3?.55:.2).build());
    }

    private static void spawns(RegisterSpawnPlacementsEvent e) {
        for (var type:java.util.List.of(GRIFFIN.get(),PEGASUS.get()))
            e.register(type,SpawnPlacementTypes.ON_GROUND,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (mob,world,reason,pos,rng)->world.getLevel().dimension()==Level.OVERWORLD
                            && ground(mob,world,pos) && world.getRawBrightness(pos,0)>8,
                    RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    static boolean ground(EntityType<?> type,net.minecraft.world.level.LevelReader world,BlockPos pos) {
        var floor=world.getBlockState(pos.below());
        if (type==PEGASUS.get()) return floor.is(Blocks.GRASS_BLOCK);
        return pos.getY()>=90 && (floor.is(Blocks.GRASS_BLOCK) || floor.is(Blocks.STONE)
                || floor.is(Blocks.SNOW_BLOCK) || floor.is(Blocks.PACKED_ICE));
    }

    record Input(int vehicle,int keys) implements CustomPacketPayload {
        static final Type<Input> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"mount_input"));
        @Override public Type<Input> type() { return TYPE; }
    }

    private static void network(RegisterPayloadHandlersEvent e) {
        e.registrar("2").playToServer(Input.TYPE,StreamCodec.composite(ByteBufCodecs.VAR_INT,Input::vehicle,
                ByteBufCodecs.VAR_INT,Input::keys,Input::new),(input,ctx)->{
            if (ctx.player() instanceof ServerPlayer player && dev.theancientsouls.core.StateSync.owner(ctx,player)
                    && !(player instanceof FakePlayer) && player.getVehicle() instanceof FlightMount mount
                    && mount.getId()==input.vehicle()) mount.controls(player,input.keys());
        });
    }

    public static boolean busy(Player player) {
        return player.getVehicle() instanceof FlightMount mount && mount.pilot(player) && mount.driving();
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void mount(EntityMountEvent e) {
        if (e.isMounting() && !e.getLevel().isClientSide && e.getEntityBeingMounted() instanceof FlightMount mount
                && !mount.mayBoard(e.getEntityMounting())) e.setCanceled(true);
    }

    // Initiation only. A bow already drawn must still reach releaseUsingItem.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent e) { if (busy(e.getEntity())) e.setCanceled(true); }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void start(LivingEntityUseItemEvent.Start e) {
        if (e.getEntity() instanceof Player player && busy(player)) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void use(PlayerInteractEvent.RightClickItem e) { if (busy(e.getEntity())) e.setCanceled(true); }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void place(PlayerInteractEvent.RightClickBlock e) { if (busy(e.getEntity())) e.setCanceled(true); }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void dig(PlayerInteractEvent.LeftClickBlock e) { if (busy(e.getEntity())) e.setCanceled(true); }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.EntityInteract e) { if (busy(e.getEntity())) e.setCanceled(true); }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interactAt(PlayerInteractEvent.EntityInteractSpecific e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }
}
