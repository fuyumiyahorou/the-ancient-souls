package dev.theancientsouls.curse.compass;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import dev.theancientsouls.expedition.BossRewards;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ImmortalCompass extends Item {
    private static final String TEXT="compass."+MOD_ID+".";
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES=DeferredRegister.create(Registries.RECIPE_SERIALIZER,MOD_ID);
    public static final DeferredItem<ImmortalCompass> ITEM=ITEMS.registerItem("immortal_compass",ImmortalCompass::new,
            new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.EPIC));
    public static final DeferredItem<Item> RESONANCE=ITEMS.registerSimpleItem("warden_resonance",
            new Item.Properties().rarity(Rarity.RARE).component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true));
    static final Supplier<RecipeSerializer<CompassRecipe>> RECIPE=RECIPES.register("immortal_compass",
            ()->new SimpleCraftingRecipeSerializer<>(CompassRecipe::new));

    private ImmortalCompass(Properties properties) { super(properties); }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        RECIPES.register(bus);
        BossRewards.register("warden",(mob,stage)->wardenReward(mob));
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(ITEM.get());
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) event.accept(RESONANCE.get());
        });
        NeoForge.EVENT_BUS.addListener(ImmortalCompass::tick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event)->{
            WATCH.clear();
            QUEUE.clear();
        });
    }

    private static void wardenReward(Mob mob) {
        if (mob.getType()!=EntityType.WARDEN || !mob.isDeadOrDying()) return;
        mob.spawnAtLocation(RESONANCE.toStack());
        dev.theancientsouls.expedition.relics.BossRelics.wardenBook(mob);
    }

    @Nullable static BlockPos target(ItemStack stack) {
        var tracker=stack.get(DataComponents.LODESTONE_TRACKER);
        if (tracker==null || tracker.tracked()) return null;
        return tracker.target().filter(p->p.dimension()==Level.NETHER).map(GlobalPos::pos).orElse(null);
    }

    static void point(ItemStack stack,@Nullable BlockPos target) {
        if (target==null) stack.remove(DataComponents.LODESTONE_TRACKER);
        else stack.set(DataComponents.LODESTONE_TRACKER,new LodestoneTracker(
                Optional.of(GlobalPos.of(Level.NETHER,target.immutable())),false));
    }

    @Override public boolean isFoil(ItemStack stack) { return target(stack)!=null; }

    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flags) {
        lines.add(Component.translatable(TEXT+"purpose").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(TEXT+"recipe").withStyle(ChatFormatting.DARK_AQUA));
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        if (player instanceof ServerPlayer p) request(p,hand,true);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand),level.isClientSide);
    }

    @Override public void inventoryTick(ItemStack stack,Level level,Entity entity,int slot,boolean selected) {
        if (entity instanceof ServerPlayer p && level.dimension()==Level.NETHER
                && (p.tickCount+p.getId())%20==0) {
            if (p.getMainHandItem()==stack) request(p,InteractionHand.MAIN_HAND,false);
            else if (p.getOffhandItem()==stack) request(p,InteractionHand.OFF_HAND,false);
        }
    }

    private record Slot(ServerPlayer player,InteractionHand hand) {}
    private static final class Order {
        final Slot slot;
        final ItemStack stack;
        final RoyalSearch search;
        long retry;
        boolean notified;
        Order(Slot slot,ItemStack stack,RoyalSearch search) {
            this.slot=slot;
            this.stack=stack;
            this.search=search;
        }
        boolean held() {
            var p=slot.player;
            return p.isAlive() && !p.isRemoved() && !p.hasDisconnected() && !p.isSpectator()
                    && p.level().dimension()==Level.NETHER && p.getItemInHand(slot.hand)==stack && stack.is(ITEM.get());
        }
    }
    private static final Map<Slot,Order> WATCH=new HashMap<>();
    private static final ArrayDeque<Order> QUEUE=new ArrayDeque<>();

    private static void say(ServerPlayer player,String id,Object... args) {
        player.displayClientMessage(Component.translatable(TEXT+id,args),true);
    }

    private static void bearing(ServerPlayer p,BlockPos target) {
        double x=p.getX()-target.getX()-.5,z=p.getZ()-target.getZ()-.5;
        int distance=(int)Math.ceil(Math.sqrt(x*x+z*z));
        if (distance<=24) say(p,"near",target.getY());
        else say(p,"distance",distance);
    }

    private static void request(ServerPlayer p,InteractionHand hand,boolean clicked) {
        if (p instanceof FakePlayer || p.isSpectator() || !p.isAlive()) return;
        if (p.level().dimension()!=Level.NETHER) {
            if (clicked) say(p,"nether");
            return;
        }
        var slot=new Slot(p,hand);
        var stack=p.getItemInHand(hand);
        if (!stack.is(ITEM.get())) return;
        var order=WATCH.get(slot);
        var old=target(stack);
        if (order!=null && order.stack==stack) {
            if (!order.search.done) {
                if (clicked) say(p,"seeking");
                return;
            }
            if (old!=null && old.equals(order.search.result) && !order.search.sites.unavailable(old)) {
                if (clicked) bearing(p,old);
                return;
            }
            if (old==null && order.retry>p.level().getGameTime()) {
                if (clicked) say(p,"empty");
                return;
            }
        }
        var sites=RoyalSearch.Nether.of(p.serverLevel());
        if (sites==null) {
            if (clicked) say(p,"empty");
            return;
        }
        var next=new Order(slot,stack,new RoyalSearch(sites,p.blockPosition(),old));
        WATCH.put(slot,next);
        QUEUE.addLast(next);
        if (clicked) say(p,"seeking");
    }

    // Round-robin, no more than four candidate/verification steps across all holders per tick.
    // A pending storage read never stalls another person's compass or captures a reference to a player.
    private static void tick(ServerTickEvent.Post event) {
        if (WATCH.isEmpty() && QUEUE.isEmpty()) return;
        WATCH.values().removeIf(order->!order.held());
        int limit=Math.min(4,QUEUE.size());
        long start=System.nanoTime();
        for (int i=0;i<limit;i++) {
            var order=QUEUE.removeFirst();
            if (WATCH.get(order.slot)!=order) continue;
            var search=order.search;
            var player=order.slot.player;
            search.step();
            if (search.redirected && !order.notified) {
                order.notified=true;
                point(order.stack,null);
                say(player,"cleared");
            }
            if (!search.done) QUEUE.addLast(order);
            else if (search.result==null) {
                order.retry=player.level().getGameTime()+1200;
                say(player,"empty");
            } else if (!search.result.equals(target(order.stack))) {
                point(order.stack,search.result);
                say(player,search.redirected ? "redirected" : "found");
            } else bearing(player,search.result);
            if (System.nanoTime()-start>=2_000_000L) break;
        }
    }
}
