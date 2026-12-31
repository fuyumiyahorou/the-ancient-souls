package dev.theancientsouls.abyss.gate;

import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.abyss.gate.AbyssGates.text;

/** A private preview, followed by an explicit shared encounter. No tickets or
 * persistent pending selections. Old cities already have the eastern pier. */
final class HeroAltar {
    private HeroAltar() {}
    private record Choice(GateData.City city,int stage,int defeated,int hero,long until) {
        boolean current(GateData.City target,long now) {
            return city==target && stage==city.won && defeated==city.defeated && now<=until;
        }
    }
    private static final Map<ServerPlayer,Choice> choices=new WeakHashMap<>();

    static Component name(int hero) { return Hero.values()[hero].type().getDescription(); }

    private static Component directions(GateData.City city) {
        var pos=city.altar();
        return text("altar",pos.getX(),pos.getZ());
    }

    static void guide(ServerPlayer player,GateData.City city) {
        if (city.won>0 && city.defeated!=255) player.sendSystemMessage(directions(city));
    }

    static void approach(GateData data,ServerPlayer p,GateData.City city) {
        if (p.tickCount%12!=0 || city.won==0 || city.defeated==255 || data.current.containsKey(city.key())) return;
        var altar=city.altar();
        if (p.blockPosition().distSqr(altar)>36*36) return;
        var level=p.serverLevel();
        level.sendParticles(p,ParticleTypes.END_ROD,false,altar.getX()-.32,altar.getY()+1.34,
                altar.getZ()+.5,6,.16,.55,.32,.01);
        var choice=choices.get(p);
        if (p.tickCount%48==0 && p.blockPosition().distSqr(altar)<64
                && (choice==null || !choice.current(city,level.getGameTime()))) p.displayClientMessage(directions(city),true);
    }

    static void click(PlayerInteractEvent.RightClickBlock event,GateData data,ServerPlayer p,GateData.City city) {
        if (city==null || !city.ready() || city.won==0 || event.getHand()!=InteractionHand.MAIN_HAND
                || !event.getItemStack().isEmpty() || !AbyssGates.player(p)
                || !city.inside(p.blockPosition()) || data.trips.containsKey(p.getUUID())
                || !p.canInteractWithBlock(event.getPos(),0) || p.isUsingItem() || p.isSleeping()) return;
        var level=p.serverLevel();
        var altar=city.altar();
        if (!event.getPos().equals(altar) && !event.getPos().equals(altar.above())) return;
        if (!level.getBlockState(altar).is(Blocks.CHISELED_DEEPSLATE) || !AbyssGates.resident(data,p,city)) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        var previous=choices.remove(p);
        long now=level.getGameTime();
        if (previous!=null && !previous.current(city,now)) previous=null;
        if (city.defeated==255) {
            p.displayClientMessage(text("roster"),true);
            return;
        }
        if (data.current.containsKey(city.key())) {
            p.displayClientMessage(text("busy"),true);
            return;
        }
        if (!p.isShiftKeyDown()) {
            int hero=city.nextHero(previous==null ? city.door.hero() : previous.hero);
            if (hero<0) return;
            choices.put(p,new Choice(city,city.won,city.defeated,hero,now+400));
            p.displayClientMessage(text("choice",name(hero),Integer.bitCount(city.defeated)),true);
            p.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.BLOCKS,.6f,.7f+hero*.1f);
            return;
        }
        if (previous==null) {
            p.displayClientMessage(directions(city),true);
            return;
        }
        if (!Encounter.deploy(data,level,city,p,previous.hero)) {
            p.displayClientMessage(text("busy"),true);
            return;
        }
        for (var other:level.players()) if (AbyssGates.home(data,other)==city)
            other.sendSystemMessage(text("summoned",name(previous.hero)));
    }
}
