package dev.theancientsouls.exploration;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.landmarks.FrontierRuin.CITY;
import static dev.theancientsouls.landmarks.FrontierRuin.CROSSING;

/** Reuse vanilla structure advancement checks. No world scans, boss spawning or prerequisite checks. */
@EventBusSubscriber(modid = MOD_ID)
public final class Discoveries {
    private Discoveries() {}

    @SubscribeEvent
    public static void onOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !(event.getContainer() instanceof ChestMenu menu)
                || !(menu.getContainer() instanceof BarrelBlockEntity barrel)
                || barrel.getLevel() != player.serverLevel() || !player.canInteractWithBlock(barrel.getBlockPos(), 1)) return;
        var kind = SiteDirectory.kind(barrel);
        if (!CITY.equals(kind) && !CROSSING.equals(kind)) return;
        var level = player.serverLevel();
        var pos = barrel.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || chunk.getBlockEntities().get(pos) != barrel
                || !SiteDirectory.get(level).valid(level, pos, kind)) return;
        var entry = level.getServer().getAdvancements().get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "exploration/" + kind));
        if (entry != null) player.getAdvancements().award(entry, "discover");
    }

    @SubscribeEvent
    public static void onDiscovery(AdvancementEvent.AdvancementEarnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var id = event.getAdvancement().id();
        if (!id.getNamespace().equals(MOD_ID)) return;
        switch (id.getPath()) {
            case "exploration/igloo", "exploration/fortress", "exploration/end_city",
                    "exploration/" + CITY, "exploration/" + CROSSING -> {
                String name = id.getPath().substring("exploration/".length());
                player.sendSystemMessage(Component.translatable("advancements." + MOD_ID + "." + name + ".clue", Component.keybind("key.sneak"), Component.keybind("key.use"))
                        .withStyle(ChatFormatting.AQUA));
            }
        }
    }
}
