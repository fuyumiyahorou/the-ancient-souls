package dev.theancientsouls.materials;

import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.core.StateSync;
import dev.theancientsouls.curse.tomb.CryptClaims;
import dev.theancientsouls.end.city.MonarchClaims;
import dev.theancientsouls.end.nest.NestClaims;
import dev.theancientsouls.illager.city.KingClaims;
import dev.theancientsouls.infernal.fortress.MarshalClaims;
import dev.theancientsouls.infernal.wild.WildClaims;
import dev.theancientsouls.myth.drakes.ElderSites;
import dev.theancientsouls.myth.east.EasternTerritory;
import dev.theancientsouls.myth.west.sites.WesternLedger;
import dev.theancientsouls.travel.orders.VillageOrders;
import dev.theancientsouls.world.CaveListening;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Client chunks lack village POIs, shrine markers and the surface heightmap. A positive
 * sighting is short-lived and never grants permission to perform the interaction. */
@EventBusSubscriber(modid = MOD_ID)
public final class InteractionSite {
    private InteractionSite() {}

    private record Sight(ResourceLocation dimension, BlockPos pos, ResourceLocation held, boolean rematch) implements CustomPacketPayload {
        static final Type<Sight> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"interaction_site"));
        @Override public Type<Sight> type() { return TYPE; }
    }
    private record Sample(Sight sight, int tick) {}
    private static final Map<ServerPlayer,Sample> SENT = new WeakHashMap<>();
    private static final Map<Player,Sample> RECEIVED = new WeakHashMap<>();

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(Sight.TYPE, StreamCodec.composite(
                ResourceLocation.STREAM_CODEC,Sight::dimension,BlockPos.STREAM_CODEC,Sight::pos,
                ResourceLocation.STREAM_CODEC,Sight::held,ByteBufCodecs.BOOL,Sight::rematch,Sight::new), (packet,context) -> {
            if (StateSync.current(context)) RECEIVED.put(context.player(),new Sample(packet,context.player().tickCount));
        });
    }

    public static boolean visible(Player player, BlockPos pos) {
        var sample = RECEIVED.get(player);
        return sample != null && player.tickCount - sample.tick < 24 && sample.sight.pos.equals(pos)
                && sample.sight.dimension.equals(player.level().dimension().location())
                && sample.sight.held.equals(BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()));
    }

    public static boolean rematch(Player player,BlockPos pos) {
        return visible(player,pos) && RECEIVED.get(player).sight.rematch;
    }

    @SubscribeEvent(receiveCanceled=true)
    public static void used(PlayerInteractEvent.RightClickBlock event) {
        var player=event.getEntity();
        // A successful offering or survey immediately invalidates the previous sighting.
        if (event.getLevel().isClientSide && player.isShiftKeyDown() && visible(player,event.getPos()))
            RECEIVED.remove(player);
    }

    @SubscribeEvent
    public static void observe(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.tickCount % 5 != 0
                || p.connection == null || !p.isAlive() || p.isSpectator() || p.isUsingItem()
                || p.containerMenu != p.inventoryMenu || p.isChangingDimension()) return;
        var level = p.serverLevel();
        var held = p.getMainHandItem();
        boolean guardian = held.is(Items.AMETHYST_SHARD);
        boolean stone = held.is(Materials.STONE_BLANK.get()) && held.isComponentsPatchEmpty();
        if (!guardian && (level.dimension() != Level.OVERWORLD || !stone && !held.is(Items.PAPER)
                && !held.is(Items.STICK) && !held.is(Items.WHEAT) && !held.is(Items.SUGAR_CANE)
                && !held.is(Items.CARROT) && !held.is(Items.BREAD) && !held.is(Items.BAKED_POTATO)
                && !held.is(Items.COOKED_COD) && !held.is(Items.ROTTEN_FLESH)
                && !held.is(Items.BONE) && !held.is(Items.STRING))) return;
        if (stone && CaveListening.remaining(p)>0) return;
        double reach = Math.min(8,p.blockInteractionRange());
        var eye = BlockPos.containing(p.getEyePosition());
        int r = (int)Math.ceil(reach)+1;
        if (!level.hasChunksAt(eye.offset(-r,-r,-r),eye.offset(r,r,r))) return;
        if (!(p.pick(reach,1,false) instanceof net.minecraft.world.phys.BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || (guardian || stone) && hit.getDirection() != Direction.UP) return;
        var pos = hit.getBlockPos();
        if (!p.canInteractWithBlock(pos,0) || !level.mayInteract(p,pos)) return;
        boolean rematch=guardian && level.getDifficulty()!=net.minecraft.world.Difficulty.PEACEFUL
                && level.getBlockState(pos).isFaceSturdy(level,pos,Direction.UP)
                && (KingClaims.altar(level,pos) || MarshalClaims.altar(level,pos) || CryptClaims.altar(level,pos)
                    || MonarchClaims.altar(level,pos) || NestClaims.altar(level,pos) || WildClaims.altar(level,pos)
                    || WesternLedger.altar(level,pos) || EasternTerritory.altar(level,pos) || ElderSites.altar(level,pos));
        if (!(guardian ? rematch || Bosses.loadedChallengeSite(level,pos)
                : stone ? CaveListening.surface(level,pos) : VillageOrders.candidate(p,pos))) return;
        var sight = new Sight(level.dimension().location(),pos,BuiltInRegistries.ITEM.getKey(held.getItem()),rematch);
        var prior = SENT.get(p);
        if (prior != null && prior.sight.equals(sight) && p.tickCount - prior.tick < 15) return;
        if (!p.connection.hasChannel(Sight.TYPE)) return;
        PacketDistributor.sendToPlayer(p,sight);
        SENT.put(p,new Sample(sight,p.tickCount));
    }
}
