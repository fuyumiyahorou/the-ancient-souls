package dev.theancientsouls.clienthud;

import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.expedition.deposits.OreResonance;
import dev.theancientsouls.materials.InteractionSite;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.primitive.PrimitiveCraft;
import dev.theancientsouls.survival.Survival;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class InteractionHints {
    private InteractionHints() {}

    private static Component current;

    private static Component melt(ItemStack stack) {
        if (stack.is(Items.SNOWBALL) || stack.is(Items.SNOW_BLOCK))
            return SurvivalHud.label("snow_hint", ClientKeys.use());
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals(MOD_ID) && id.getPath().equals("flask")
                ? SurvivalHud.label("flask_hint", ClientKeys.use()) : null;
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var hint = melt(event.getItemStack());
        if (hint != null) event.getToolTip().add(hint.copy().withStyle(ChatFormatting.AQUA));
    }

    private static Component action(String key, boolean sneak) {
        var keys = Component.empty();
        if (sneak) keys.append(ClientKeys.sneak()).append("+");
        return keys.append(ClientKeys.use()).append("  ").append(SurvivalHud.label("interact." + key));
    }

    private static Component context(Player player, HitResult target) {
        if (target == null || target.getType() == HitResult.Type.ENTITY || player.isSleeping() || player.isUsingItem()
                || player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) return null;
        var main = player.getMainHandItem();
        var off = player.getOffhandItem();
        if (main.isEmpty() && Survival.water(player) < 20 && Survival.source(player)) return action("sip",true);
        if (!(target instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        var pos = hit.getBlockPos();
        var level = player.level();
        if (!level.hasChunkAt(pos) || !player.canInteractWithBlock(pos,0)) return null;
        var face = hit.getDirection();
        var state = level.getBlockState(pos);
        if (CampfireBlock.isLitCampfire(state)) {
            if (main.isEmpty() && off.isEmpty()) return action("survey",true);
            if (state.is(Blocks.CAMPFIRE) && !player.isCreative()) {
                var stack = main.isEmpty() ? off : main;
                if (Survival.water(player) < 20 || !stack.is(Items.SNOWBALL) && !stack.is(Items.SNOW_BLOCK)) {
                    var hint = melt(stack);
                    if (hint != null) return hint;
                }
            }
        }
        if (main.isEmpty()) return null;
        if (state.is(Materials.ASSEMBLY_TABLE.get())) {
            if (GearPolicy.disabled(main)) return action("reclaim",false);
            var choice = Honing.suggestion(main,off);
            if (choice != null) return choice == Honing.Improvement.REINFORCE
                    ? action("reinforce",true) : action("hone",false);
        }
        if (state.is(Blocks.GRINDSTONE) && GearPolicy.disabled(main)) return action("reclaim",true);
        var step = PrimitiveCraft.candidate(player,pos,face);
        if (step != null) return action(switch (step) {
            case KNAP_AXE -> "knap_axe";
            case KNAP_PICK -> "knap_pick";
            case GRIND_AXE, GRIND_PICK -> "grind";
            case DRY -> "dry";
            case FIRE -> "fire";
        },true);
        if (InteractionSite.visible(player,pos)) {
            if (state.is(Blocks.BELL)) return action(main.is(Items.PAPER) || main.is(Items.STICK) ? "orders" : "deliver",true);
            if (face == Direction.UP && main.is(Items.AMETHYST_SHARD))
                return action(InteractionSite.rematch(player,pos) ? "rematch" : "guardian",true);
            if (face == Direction.UP && main.is(Materials.STONE_BLANK.get()) && main.isComponentsPatchEmpty())
                return action("listen",true);
        }
        return !player.isCreative() && OreResonance.candidate(player,pos) ? action("ore",true) : null;
    }

    @SubscribeEvent
    public static void sample(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        current = SurvivalHud.headingVisible() && mc.options.getCameraType().isFirstPerson()
                ? context(mc.player,mc.hitResult) : null;
    }

    @SubscribeEvent
    public static void draw(RenderGuiLayerEvent.Post event) {
        if (current == null || !VanillaGuiLayers.CROSSHAIR.equals(event.getName()) || !SurvivalHud.headingVisible()) return;
        var graphics = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        int cx = graphics.guiWidth()/2, y = graphics.guiHeight()/2 + 19;
        var lines = font.split(current,Math.min(260,graphics.guiWidth()-24));
        for (var line : lines) {
            int width = font.width(line);
            graphics.fill(cx-width/2-3,y-1,cx+(width+1)/2+3,y+font.lineHeight+1,0x88000000);
            graphics.drawString(font,line,cx-width/2,y,0xfff4dd);
            y += font.lineHeight + 2;
        }
    }
}
