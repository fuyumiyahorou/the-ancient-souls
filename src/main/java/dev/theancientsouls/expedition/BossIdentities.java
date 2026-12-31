package dev.theancientsouls.expedition;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Registry ids, not display names, determine first-kill credit. Withers retain their birthplace. */
@EventBusSubscriber(modid=MOD_ID)
public final class BossIdentities {
    private BossIdentities() {}
    public record Identity(String id,int weight,ResourceKey<Level> dimension,boolean apex) {
        public Identity {
            if (id==null || !id.matches("[a-z0-9_.:/-]{1,128}") || weight<1 || weight>5 || !mainWorld(dimension))
                throw new IllegalArgumentException("Invalid expedition boss "+id);
        }
    }
    private static final String ORIGIN=MOD_ID+":wither_origin";
    private static final Identity OVERWORLD=new Identity("wither",3,Level.OVERWORLD,false);
    private static final Identity NETHER=new Identity("wither_nether",4,Level.NETHER,false);
    private static final Identity END=new Identity("wither_end",4,Level.END,false);
    private static final Identity DRAGON=new Identity("ender_dragon",5,Level.END,true);
    private static final Map<ResourceLocation,Identity> ADDITIONAL=new ConcurrentHashMap<>();

    static boolean mainWorld(ResourceKey<Level> key) {
        return key==Level.OVERWORLD || key==Level.NETHER || key==Level.END;
    }

    /** Call during content registration; one dedicated entity type per kind. No command tags grant a seal. */
    public static void registerBoss(ResourceLocation type,Identity identity) {
        if (type.getNamespace().equals("minecraft")) throw new IllegalArgumentException("Vanilla boss override");
        var prior=ADDITIONAL.putIfAbsent(type,identity);
        if (prior!=null && !prior.equals(identity)) throw new IllegalStateException("Conflicting boss type "+type);
    }

    private static byte variant(ResourceKey<Level> dimension) {
        return (byte)(dimension==Level.OVERWORLD?1:dimension==Level.NETHER?2:dimension==Level.END?3:0);
    }

    private static byte variant(LivingEntity mob) {
        var data=mob.getPersistentData();
        return data.contains(ORIGIN) ? data.getByte(ORIGIN) : variant(mob.level().dimension());
    }

    public static boolean isVoidWither(LivingEntity mob) {
        return mob instanceof WitherBoss && variant(mob)==3;
    }

    public static Identity of(Mob mob) {
        if (mob instanceof WitherBoss) return switch (variant(mob)) {
            case 1 -> OVERWORLD;
            case 2 -> NETHER;
            case 3 -> END;
            default -> null;
        };
        if (mob.getType()==EntityType.ENDER_DRAGON) return mob.level().dimension()==Level.END ? DRAGON : null;
        if (ADDITIONAL.isEmpty()) return null;
        var kind=ADDITIONAL.get(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
        return kind!=null && kind.dimension()==mob.level().dimension() ? kind : null;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void join(EntityJoinLevelEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !(e.getEntity() instanceof WitherBoss mob)) return;
        // Pre-upgrade withers have no stored origin; lock to the first loaded dimension exactly once.
        var data=mob.getPersistentData();
        if (!data.contains(ORIGIN)) data.putByte(ORIGIN,variant(level.dimension()));
        var kind=of(mob);
        if (kind!=null && !mob.hasCustomName()) mob.setCustomName(Component.translatable("boss."+MOD_ID+"."+kind.id()));
    }

    private record Mark(int id,java.util.UUID uuid,byte kind) implements CustomPacketPayload {
        private static final Type<Mark> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"wither_identity"));
        @Override public Type<Mark> type() { return TYPE; }
    }

    public static void register(IEventBus bus) { bus.addListener(BossIdentities::network); }

    private static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Mark.TYPE,StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Mark::id,UUIDUtil.STREAM_CODEC,Mark::uuid,ByteBufCodecs.BYTE,Mark::kind,Mark::new),
                (mark,ctx)->{
                    if (dev.theancientsouls.core.StateSync.current(ctx) && mark.kind>=0 && mark.kind<=3 && ctx.player().level().getEntity(mark.id) instanceof WitherBoss mob
                            && mob.getUUID().equals(mark.uuid)) mob.getPersistentData().putByte(ORIGIN,mark.kind);
                });
    }

    @SubscribeEvent
    public static void track(PlayerEvent.StartTracking e) {
        if (e.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer) && p.connection!=null
                && e.getTarget() instanceof WitherBoss mob && p.connection.hasChannel(Mark.TYPE))
            PacketDistributor.sendToPlayer(p,new Mark(mob.getId(),mob.getUUID(),variant(mob)));
    }
}
