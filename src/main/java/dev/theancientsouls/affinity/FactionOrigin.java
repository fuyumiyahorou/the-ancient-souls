package dev.theancientsouls.affinity;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Vex;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the faction travels to observers. No summoner or team information is needed on the client. */
@EventBusSubscriber(modid=MOD_ID)
public final class FactionOrigin {
    private static final String KEY=MOD_ID+":faction_origin";

    private FactionOrigin() {}

    static boolean allowed(Affinity side) {
        return side==Affinity.ILLAGER || side==Affinity.GOLD || side==Affinity.ENDER;
    }

    private static Affinity decode(String value) {
        return switch (value) {
            case "ILLAGER" -> Affinity.ILLAGER;
            case "GOLD" -> Affinity.GOLD;
            case "ENDER" -> Affinity.ENDER;
            default -> null;
        };
    }

    static Affinity side(Mob mob) {
        if (mob instanceof TamableAnimal pet && pet.isTame()) return null;
        return decode(mob.getPersistentData().getString(KEY));
    }

    static boolean illagerSummon(Vex vex) {
        var data=vex.getPersistentData();
        if (data.contains(KEY)) return side(vex)==Affinity.ILLAGER;
        // Vanilla sets its owner before adding the vex. Also support queries during construction.
        var owner=vex.getOwner();
        return owner!=null && !(owner instanceof Vex) && Affinity.ILLAGER.matches(owner);
    }

    @SubscribeEvent
    public static void summon(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof Vex vex)
                || vex.getPersistentData().contains(KEY)) return;
        // Capture negatives too. Loading a legacy orphan must never grant a new faction.
        vex.getPersistentData().putString(KEY,illagerSummon(vex)?Affinity.ILLAGER.name():"NONE");
    }

    static boolean mark(Mob mob,Affinity side) {
        if (!(mob.level() instanceof ServerLevel server) || !server.getServer().isSameThread()
                || mob instanceof Vex || !mob.getType().is(Affinity.BEASTS)
                || mob instanceof TamableAnimal pet && pet.isTame() || !allowed(side)) return false;
        if (side==side(mob)) return true;
        mob.getPersistentData().putString(KEY,side.name());
        if (mob.isAddedToLevel()) PacketDistributor.sendToPlayersTrackingEntity(mob,new Mark(mob,side));
        return true;
    }

    @SubscribeEvent
    public static void convert(LivingConversionEvent.Post event) {
        if (event.getEntity() instanceof Mob from && event.getOutcome() instanceof Mob to
                && from.getType().is(Affinity.BEASTS)) mark(to,side(from));
    }

    private record Mark(int id,UUID uuid,String side) implements CustomPacketPayload {
        Mark(Mob mob,Affinity side) { this(mob.getId(),mob.getUUID(),side.name()); }
        static final Type<Mark> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"faction_origin"));
        @Override public Type<Mark> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Mark.TYPE,StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Mark::id,UUIDUtil.STREAM_CODEC,Mark::uuid,
                ByteBufCodecs.stringUtf8(12),Mark::side,Mark::new),(mark,ctx)->{
            if (!dev.theancientsouls.core.StateSync.current(ctx)) return;
            var world=ctx.player().level();
            if (world.isClientSide() && decode(mark.side)!=null && world.getEntity(mark.id) instanceof Mob mob
                    && mob.getUUID().equals(mark.uuid)) mob.getPersistentData().putString(KEY,mark.side);
        });
    }

    @SubscribeEvent
    public static void track(PlayerEvent.StartTracking event) {
        if (!(event.getTarget() instanceof Mob mob) || !(mob instanceof Vex || mob.getType().is(Affinity.BEASTS))
                || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.connection==null || !player.connection.hasChannel(Mark.TYPE)) return;
        var side=side(mob);
        if (side!=null) PacketDistributor.sendToPlayer(player,new Mark(mob,side));
    }
}
