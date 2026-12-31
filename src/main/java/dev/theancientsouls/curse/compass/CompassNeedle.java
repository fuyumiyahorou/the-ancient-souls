package dev.theancientsouls.curse.compass;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class CompassNeedle {
    private CompassNeedle() {}
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(()->ItemProperties.register(ImmortalCompass.ITEM.get(),ResourceLocation.withDefaultNamespace("angle"),
                new CompassItemPropertyFunction((world,stack,entity)->{
                    var target=ImmortalCompass.target(stack);
                    return target==null ? null : GlobalPos.of(Level.NETHER,target);
                })));
    }
}
