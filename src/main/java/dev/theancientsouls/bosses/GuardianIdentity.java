package dev.theancientsouls.bosses;

import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Vanilla spawn packets don't include command tags. Send only the boss bit after pairing. */
@EventBusSubscriber(modid = MOD_ID)
public final class GuardianIdentity {
    static final String MARK = MOD_ID + ":boss";

    private GuardianIdentity() {}

    private record Mark(int entity, UUID uuid) implements CustomPacketPayload {
        static final Type<Mark> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "guardian"));
        @Override public Type<Mark> type() { return TYPE; }
    }

    private static boolean supported(Entity e) {
        var type = e.getType();
        return type == EntityType.STRAY || type == EntityType.BLAZE || type == EntityType.PHANTOM;
    }

    public static boolean isGuardian(Entity e) {
        return e != null && supported(e) && e.getTags().contains(MARK);
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Mark.TYPE, StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Mark::entity, UUIDUtil.STREAM_CODEC, Mark::uuid, Mark::new),
            (msg, ctx) -> {
                if (!dev.theancientsouls.core.StateSync.current(ctx)) return;
                var entity = ctx.player().level().getEntity(msg.entity());
                if (entity != null && msg.uuid().equals(entity.getUUID()) && supported(entity))
                    entity.addTag(MARK);
            });
    }

    @SubscribeEvent
    public static void pair(PlayerEvent.StartTracking event) {
        Entity target = event.getTarget();
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                && isGuardian(target) && player.connection != null && player.connection.hasChannel(Mark.TYPE))
            PacketDistributor.sendToPlayer(player, new Mark(target.getId(), target.getUUID()));
    }
}
