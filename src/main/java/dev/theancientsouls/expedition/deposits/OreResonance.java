package dev.theancientsouls.expedition.deposits;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Old terrain can yield a sample without any retroactive writes, even before crafting a rod. */
@EventBusSubscriber(modid=MOD_ID)
public final class OreResonance {
    private static final int COPPER = 4;
    private static final long DAY = 24_000L;

    private OreResonance() {}

    public static boolean equipped(Player player) {
        return player.getOffhandItem().is(Items.COPPER_INGOT)
                && player.getMainHandItem().canPerformAction(ItemAbilities.PICKAXE_DIG);
    }

    private static boolean matches(DormantVeins.Mineral mineral,Level level,BlockPos pos,BlockState host) {
        if (mineral.dimension() != level.dimension() || pos.getY() < mineral.minY()
                || pos.getY() > mineral.maxY() || !mineral.accepts(host)) return false;
        if (level.dimension() != Level.END) return true;
        long x = pos.getX(), z = pos.getZ();
        return x*x+z*z >= 1040L*1040L;
    }

    /** Only the owner snapshot crosses the network. Missing or stale data cannot grant rewards. */
    public static boolean candidate(Player player,BlockPos pos) {
        if (!equipped(player) || player.isCreative() || player.isSpectator()) return false;
        var level = player.level();
        int stage = player instanceof ServerPlayer p ? WorldPressure.stage(p.serverLevel())
                : PlayerState.permanent(player).getByte("ore_stage");
        if (stage <= 0) return false;
        var chunk = level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk == null) return false;
        var host = chunk.getBlockState(pos);
        for (var mineral : DormantVeins.minerals()) {
            if (mineral.stage() <= stage && matches(mineral,level,pos,host)
                    && mineral.habitat(chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()),
                    QuartPos.fromBlock(pos.getY()),QuartPos.fromBlock(pos.getZ())))) return true;
        }
        return false;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)
                || player instanceof FakePlayer || !player.isAlive() || player.isSpectator() || player.isCreative()
                || !player.isShiftKeyDown() || !equipped(player)) return;
        var level = player.serverLevel();
        var pos = event.getPos();
        if (!player.canInteractWithBlock(pos,0) || !level.mayInteract(player,pos)) return;
        var chunk = level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk == null) return;
        var host = chunk.getBlockState(pos);
        boolean rock = false;
        for (var mineral : DormantVeins.minerals()) if (mineral.accepts(host)) { rock = true; break; }
        if (!rock || player.getCooldowns().isOnCooldown(Items.COPPER_INGOT)) return;
        var biome = chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()),QuartPos.fromBlock(pos.getY()),
                QuartPos.fromBlock(pos.getZ()));
        var feedback = extract(player,pos,host,biome,WorldPressure.generationStage(level),level.getGameTime());
        player.getCooldowns().addCooldown(Items.COPPER_INGOT,20);
        player.displayClientMessage(feedback,true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    static Component extract(ServerPlayer player,BlockPos pos,BlockState host,Holder<Biome> biome,int stage,long now) {
        var copper = player.getOffhandItem();
        if (!equipped(player) || copper.getCount() < COPPER) return text("resonance_cost");
        var data = PlayerState.permanent(player);
        long wait = Long.MAX_VALUE;
        Component required = null;
        for (var mineral : DormantVeins.minerals()) {
            if (stage < mineral.stage() || !matches(mineral,player.level(),pos,host) || !mineral.habitat(biome)) continue;
            var ore = mineral.ore().get();
            if (!player.getMainHandItem().isCorrectToolForDrops(ore.defaultBlockState())) {
                required = ore.getName();
                continue;
            }
            var key = "resonance_"+mineral.ore().getId().getPath();
            long ready = data.getLong(key);
            if (ready > now) {
                wait = Math.min(wait,ready-now);
                continue;
            }
            // One item: a full inventory must not spend copper or start a cooldown.
            var sample = mineral.product().toStack();
            var name = sample.getHoverName();
            if (!player.getInventory().add(sample)) return Component.translatable("assembly."+MOD_ID+".need_space");
            copper.shrink(COPPER);
            data.putLong(key,now+DAY);
            player.getInventory().setChanged();
            return text("resonance",name);
        }
        if (wait != Long.MAX_VALUE) return text("resonance_wait",(wait+19)/20);
        return required == null ? text("resonance_quiet") : text("resonance_pick",required);
    }

    private static Component text(String key,Object... args) {
        return Component.translatable("prospecting."+MOD_ID+"."+key,args);
    }
}
