package dev.theancientsouls.realms;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

@EventBusSubscriber(modid=MOD_ID)
public final class RealmRooms {
    private record Guide(RealmSite site,List<BlockPos> path,int end) {}
    private static final Map<ServerPlayer,Guide> ACTIVE=new WeakHashMap<>();
    private RealmRooms() {}

    static boolean blocked(int x,int z) {
        return (x==-16 && (z==-16 || z==-15)) || (z==-20 && x>=-18 && x<=-14 && x%2==0);
    }

    static BlockState controls(int x,int y) {
        if (x%2==0) {
            if (y==1) return POLISHED_BLACKSTONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE,AttachFace.WALL)
                    .setValue(ButtonBlock.FACING,Direction.SOUTH);
            if (y==2) return DARK_OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING,Direction.SOUTH);
        }
        return AIR.defaultBlockState();
    }

    private static Component text(String key) {
        return Component.translatable("realm."+MOD_ID+".guide."+key);
    }

    static void inscribe(WorldGenLevel level,BlockPos pos,RealmSite site) {
        if (level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel) {
            var random=net.minecraft.util.RandomSource.create(site.seed()^pos.asLong());
            boolean stores=(pos.getX()>site.center().getX())==((site.seed()&4)==0);
            var stock=switch (site.kind()) {
                case 1 -> Items.PRISMARINE_CRYSTALS;
                case 2 -> Items.MAGMA_CREAM;
                default -> Items.POPPED_CHORUS_FRUIT;
            };
            barrel.setItem(0,new ItemStack(stores?stock:Items.BAKED_POTATO,2+random.nextInt(3)));
            barrel.setItem(1,new ItemStack(stores?Items.LEATHER:Items.ARROW,2+site.stage()));
            barrel.setChanged();
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) return;
        int wing=(pos.getX()-site.center().getX()+18)/2;
        var label=new SignText().setColor(DyeColor.WHITE).setHasGlowingText(true)
                .setMessage(0,text("title"+site.kind())).setMessage(1,text("wing"+wing))
                .setMessage(2,text("press")).setMessage(3,text("return"));
        var tag=new CompoundTag();
        tag.put("front_text",SignText.DIRECT_CODEC.encodeStart(
                level.registryAccess().createSerializationContext(NbtOps.INSTANCE),label).getOrThrow());
        tag.putBoolean("is_waxed",true);
        sign.loadCustomOnly(tag,level.registryAccess());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void select(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || event.getHand()!=InteractionHand.MAIN_HAND || !player.isAlive()) return;
        var level=player.serverLevel();
        var pos=event.getPos();
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(POLISHED_BLACKSTONE_BUTTON)
                || !player.canInteractWithBlock(pos,0)) return;
        var site=RealmStructure.find(level,pos);
        if (site==null) return;
        var relative=pos.subtract(site.center());
        int dx=relative.getX()+18;
        if (relative.getY()!=1 || relative.getZ()!=-20 || dx<0 || dx>4 || dx%2!=0) return;
        // Two people can select the same destination even while a button is still depressed.
        var previous=ACTIVE.get(player);
        if (previous!=null && previous.end-player.tickCount>2390) return;
        var route=new RealmLayout(site).route(dx/2);
        if (route.isEmpty()) return;
        ACTIVE.put(player,new Guide(site,route,player.tickCount+2400));
        player.displayClientMessage(text("follow").copy().append(" ").append(text("wing"+dx/2)),true);
    }

    @SubscribeEvent
    public static void guide(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount%12!=0 || ACTIVE.isEmpty()) return;
        var guide=ACTIVE.get(player);
        if (guide==null) return;
        var path=guide.path;
        if (guide.end<=player.tickCount || !player.isAlive() || player.isSpectator()
                || player.level().dimension()!=guide.site.dimension() || path.getLast().closerToCenterThan(player.position(),3)) {
            ACTIVE.remove(player);
            return;
        }
        int nearest=-1;
        double best=6*6;
        for (int i=0;i<path.size();i++) {
            double d=path.get(i).distToCenterSqr(player.position());
            if (d<best) { nearest=i; best=d; }
        }
        if (nearest<0) return;
        var level=player.serverLevel();
        var effect=switch (guide.site.kind()) {
            case 1 -> ParticleTypes.GLOW;
            case 2 -> ParticleTypes.SMALL_FLAME;
            default -> ParticleTypes.END_ROD;
        };
        for (int i=nearest+1;i<path.size() && i<=nearest+4;i++) {
            var p=path.get(i);
            if (level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)==null) break;
            level.sendParticles(player,effect,false,p.getX()+.5,p.getY()+.25,p.getZ()+.5,2,.025,.025,.025,0);
        }
    }

    @SubscribeEvent public static void reset(ServerStoppedEvent event) { ACTIVE.clear(); }
}
