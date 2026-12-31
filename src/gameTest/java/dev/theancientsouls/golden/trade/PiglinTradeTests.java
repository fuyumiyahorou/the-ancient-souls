package dev.theancientsouls.golden.trade;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import dev.theancientsouls.materials.Materials;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PiglinTradeTests {
    private static final class Customer extends ServerPlayer implements AutoCloseable {
        final EmbeddedChannel channel;
        Customer(Piglin pig,String name) {
            super(pig.getServer(),pig.getServer().overworld(),new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());
            var conn=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(conn);
            NetworkRegistry.configureMockConnection(conn);
            var cookie=new CommonListenerCookie(getGameProfile(),0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            pig.getServer().getPlayerList().placeNewPlayer(conn,this,cookie);
            setGameMode(GameType.SURVIVAL);
            setPos(pig.position());
            getInventory().clearContent();
            setItemSlot(EquipmentSlot.HEAD,Equipment.assemble(Fittings.core("golden_helmet"),new ItemStack(Items.STICK),
                    new ItemStack(Items.STRING)));
        }

        @Override public void close() {
            closeContainer();
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    private static Piglin adult(GameTestHelper t) {
        Piglin pig=t.spawn(EntityType.PIGLIN,2,1,2);
        pig.setBaby(false);
        pig.setImmuneToZombification(true);
        pig.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
        return pig;
    }

    @GameTest(template="empty",batch="gold_market_live")
    public static void actualMenuSharedPaymentAndRevocation(GameTestHelper t) {
        var pig=adult(t);
        PiglinTrade.assign(pig,Role.CARAVAN,2);
        var merchant=(PiglinMerchant)pig;
        try (var a=new Customer(pig,"GoldShopper");var b=new Customer(pig,"SecondBuyer")) {
            a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.GOLD_INGOT,20));
            t.assertTrue(pig.mobInteract(a,InteractionHand.MAIN_HAND).consumesAction() && a.containerMenu instanceof MerchantMenu
                    && a.getMainHandItem().getCount()==20 && pig.getOffhandItem().isEmpty(),"direct ingot changed hands");
            var menu=(MerchantMenu)a.containerMenu;
            // Hold the restock clock still for this two-player stock test, even during work hours.
            PiglinTrade.data(pig).putLong("Day",Math.floorDiv(t.getLevel().getDayTime(),24000));
            PiglinTrade.data(pig).putInt("Restocks",2);
            PiglinTrade.visit(pig,b);
            t.assertTrue(menu.stillValid(a) && b.containerMenu==b.inventoryMenu,"simultaneous access");
            for (var wrong:new net.minecraft.world.item.Item[]{Items.GOLD_NUGGET,Items.GOLD_BLOCK,Items.IRON_INGOT}) {
                menu.getSlot(0).set(new ItemStack(wrong,12));
                t.assertTrue(!menu.getSlot(2).hasItem(),"accepted non-currency");
            }
            menu.getSlot(0).set(a.getMainHandItem().split(12));
            for (int i=1;i<=12;i++) {
                menu.clicked(2,0,ClickType.PICKUP,a);
                t.assertTrue(menu.getCarried().is(Items.GRAVEL) && menu.getCarried().getCount()==12
                        && menu.getSlot(0).getItem().getCount()==12-i && merchant.getVillagerXp()==2*i,"payment "+i);
                menu.setCarried(ItemStack.EMPTY);
            }
            menu.getSlot(0).set(a.getMainHandItem().split(1));
            t.assertTrue(!menu.getSlot(2).hasItem() && menu.getOffers().getFirst().isOutOfStock()
                    && menu.getOffers().size()>5,"stock or level");
            a.setItemSlot(EquipmentSlot.HEAD,ItemStack.EMPTY);
            t.assertTrue(!menu.stillValid(a),"unarmoured customer");
            merchant.ancient$market(false).tick(t.getLevel());
            t.assertTrue(a.containerMenu==a.inventoryMenu && a.getInventory().countItem(Items.GOLD_INGOT)==8,"refund");
            PiglinTrade.visit(pig,b);
            t.assertTrue(b.containerMenu instanceof MerchantMenu && merchant.getTradingPlayer()==b
                    && merchant.getOffers().getFirst().isOutOfStock(),"buyer reset stock");
            pig.getBrain().setMemory(MemoryModuleType.ANGRY_AT,b.getUUID());
            t.assertTrue(!b.containerMenu.stillValid(b),"anger ignored");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="gold_market_calendar")
    public static void stockAndRoleSurviveReload(GameTestHelper t) {
        var pig=adult(t);
        PiglinTrade.assign(pig,Role.COURT,4);
        var merchant=(PiglinMerchant)pig;
        var market=merchant.ancient$market(true);
        var guest=t.makeMockPlayer(GameType.CREATIVE);
        market.customer(guest);
        market.purchase(market.offers().getFirst());
        t.assertTrue(!market.restock(1999,1999) && market.restock(2000,2000)
                && !market.restock(2100,2100),"first work slot");
        market.purchase(market.offers().getFirst());
        var other=EntityType.PIGLIN.create(t.getLevel());
        other.load(pig.saveWithoutId(new CompoundTag()));
        var copy=((PiglinMerchant)other).ancient$market(true);
        copy.customer(guest);
        t.assertTrue(PiglinTrade.role(other)==Role.COURT && PiglinTrade.tribe(other)==4
                && copy.offers().getFirst().getUses()==1 && copy.xp()==4,"stock or role lost");
        t.assertTrue(!copy.restock(4400,4400) && copy.restock(4401,4401),"boundary");
        copy.purchase(copy.offers().getFirst());
        t.assertTrue(!copy.restock(7000,7000) && !copy.restock(9000,9000)
                && copy.restock(26000,26000) && copy.xp()==6,"daily cap");
        copy.purchase(copy.offers().getFirst());
        t.assertTrue(!copy.restock(3000,30000),"calendar rewind");
        t.succeed();
    }

    @GameTest(template="empty",batch="gold_market_rewards")
    public static void gatedGoodsAcrossAllTribes(GameTestHelper t) {
        var level=t.getLevel();
        try (var ignored=new DelveBattlePressure(level)) {
            var pig=adult(t);
            PiglinTrade.data(pig).putInt("Xp",250);
            var novice=new PiglinMarket(pig);
            t.assertTrue(novice.rank()==5 && novice.offers().stream().noneMatch(o->o.getCostA().getCount()==12
                    || o.getCostA().getCount()==32),"world gate");
            for(int i=0;i<9;i++) WorldPressure.record(level,"boss","trade_test_"+i,3);
            for(int i=0;i<4;i++) for(String type:new String[]{"special","elite"})
                WorldPressure.record(level,type,"trade_test_"+i,3);
            t.assertTrue(WorldPressure.stage(level)>=3,"world stage");
            var supplies=new ItemStack[]{Materials.STEEL_INGOT.toStack(3),ExpeditionOres.PYRE_GEM.toStack(2),
                    new ItemStack(Items.LAPIS_LAZULI,16),Materials.FROST_FLUX.toStack(3),new ItemStack(Items.OBSIDIAN,12)};
            var rare=new ItemStack[]{new ItemStack(Items.DIAMOND,2),new ItemStack(Items.NETHERITE_SCRAP),
                    new ItemStack(Items.EMERALD,8),ExpeditionOres.RIME_GEM.toStack(5),ExpeditionOres.PYRE_GEM.toStack(5)};
            var used=new CompoundTag();
            used.putInt("alloy",2);
            used.putInt("part",1);
            PiglinTrade.data(pig).put("Used",used);
            for(int i=0;i<5;i++) {
                PiglinTrade.assign(pig,Role.TRADER,i);
                int advanced=0,commonOffers=0,rareOffers=0;
                for(var offer:new PiglinMarket(pig).offers()) {
                    var result=offer.getResult();
                    t.assertTrue(offer.getCostA().is(Items.GOLD_INGOT) && offer.getCostB().isEmpty()
                            && !result.is(Items.GOLD_INGOT),"currency");
                    t.assertTrue(!Equipment.isHead(result) && !Equipment.isEquipment(result),"finished equipment or head");
                    if (offer.getCostA().getCount()==12) {
                        t.assertTrue(ItemStack.matches(result,supplies[i]) && offer.getMaxUses()==3 && offer.getUses()==2,
                                "wrong supplies or reset stock "+i);
                        commonOffers++;
                    }
                    if (offer.getCostA().getCount()==32) {
                        t.assertTrue(ItemStack.matches(result,rare[i]) && offer.getMaxUses()==2 && offer.getUses()==1,
                                "wrong rare goods or reset stock "+i);
                        rareOffers++;
                    }
                    if (result.has(DataComponents.STORED_ENCHANTMENTS))
                        for(var key:result.get(DataComponents.STORED_ENCHANTMENTS).keySet()) {
                            t.assertTrue(!RuneTiers.PINNACLE.equals(RuneTiers.tier(key)),"pinnacle");
                            if (RuneTiers.ADVANCED.equals(RuneTiers.tier(key))) advanced++;
                        }
                }
                t.assertTrue(advanced==1 && commonOffers==1 && rareOffers==1,"tribe catalogue "+i);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="gold_market_protection")
    public static void ingotsAndBystanders(GameTestHelper t) {
        var pig=adult(t);
        var stack=new ItemStack(Items.GOLD_INGOT,3);
        t.assertTrue(!pig.wantsToPickUp(stack),"floor pickup");
        pig.setItemInHand(InteractionHand.OFF_HAND,stack);
        t.assertTrue(PiglinTrade.refund(pig) && !PiglinTrade.refund(pig),"legacy refund");
        var drops=t.getLevel().getEntitiesOfClass(ItemEntity.class,pig.getBoundingBox().inflate(1),e->e.getItem().is(Items.GOLD_INGOT));
        t.assertTrue(drops.size()==1 && drops.getFirst().getItem().getCount()==3,"legacy gold lost");
        drops.getFirst().discard();
        var blaze=t.spawn(EntityType.BLAZE,3,1,2);
        PiglinTrade.assign(pig,Role.TRADER,1);
        blaze.setTarget(pig);
        t.assertTrue(blaze.getTarget()==null && Skirmishes.protectedPair(pig,blaze),"trader selected");
        var ball=EntityType.SMALL_FIREBALL.create(t.getLevel());
        ball.setOwner(blaze);
        var impact=new ProjectileImpactEvent(ball,new EntityHitResult(pig));
        NeoForge.EVENT_BUS.post(impact);
        t.assertTrue(impact.isCanceled() && ball.isRemoved(),"stray fireball");
        PiglinTrade.assign(pig,Role.ESCORT,1);
        Skirmishes.seek(blaze);
        Skirmishes.seek(pig);
        t.assertTrue(blaze.getTarget()==pig && pig.getTarget()==blaze,"escort did not engage");
        var wearer=t.makeMockPlayer(GameType.SURVIVAL);
        wearer.setPos(pig.position());
        wearer.setItemSlot(EquipmentSlot.HEAD,Equipment.assemble(Fittings.core("golden_helmet"),new ItemStack(Items.STICK),
                new ItemStack(Items.STRING)));
        pig.getBrain().setMemory(MemoryModuleType.NEAREST_VISIBLE_ATTACKABLE_PLAYER,wearer);
        t.assertTrue(PiglinAi.isWearingGold(wearer) && Skirmishes.choose(pig,java.util.Optional.empty()).isEmpty(),"escort pass");
        for (Role role:new Role[]{Role.ROYAL,Role.ELITE}) {
            PiglinTrade.assign(pig,role,0);
            t.assertTrue(Skirmishes.choose(pig,java.util.Optional.empty()).orElseThrow()==wearer && !role.sells(),"guard");
        }
        t.succeed();
    }
}
