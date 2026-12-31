package dev.theancientsouls.core;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.food.CampKitchen;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.trauma.FieldMedicine;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.DelveBattlePressure;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.Level;
import net.minecraft.world.effect.MobEffects;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PotentialTests {
    private static final String BATCH="potential_transactions";
    private static final int SLOT=14;
    private PotentialTests() {}

    private static void suit(ServerPlayer p,boolean worn) {
        var slots=List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET);
        var parts=List.of("helmet","chestplate","leggings","boots");
        for (int i=0;i<4;i++)
            p.setItemSlot(slots.get(i),worn ? Equipment.assemble(Fittings.core("netherite_"+parts.get(i)),
                    Items.STICK.getDefaultInstance(),Items.STRING.getDefaultInstance()) : ItemStack.EMPTY);
        Trauma.reconcile(p);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void temporaryDebtAndMedicalLimits(GameTestHelper t) {
        GameProfile profile;
        try (var p=new Survivor(t)) {
            profile=p.getGameProfile();
            var state=PlayerState.vitals(p);
            state.remove("hp_temporary");
            state.putFloat("hp_left_arm",4);
            state.putFloat("hp_chest",.25f);
            state.putFloat("hp_right_leg",0);
            suit(p,true);
            t.assertTrue(java.util.Arrays.equals(PlayerState.temporary(p),new int[]{3,2,2,2,2,2})
                    && Trauma.hp(p,2)==6 && Trauma.hp(p,1)==2.25f && Trauma.hp(p,5)==0,"old wound migration");
            state.putFloat("hp_head",2.5f);
            for (int n=0;n<5;n++) {
                suit(p,false);
                t.assertTrue(Trauma.hp(p,0)==1 && Trauma.hp(p,1)==.25f && Trauma.hp(p,5)==0,"fractional floor");
                suit(p,true);
                t.assertTrue(Trauma.hp(p,0)==2.5f && Trauma.hp(p,1)==2.25f && Trauma.hp(p,5)==0,"free swap healing");
            }
            suit(p,false);
            var synced=PlayerState.snapshot(p).getCompound("vitals");
            t.assertTrue(state.contains("hp_debt") && !synced.contains("hp_debt") && !synced.contains("hp_temporary"),
                    "missing debt or private history leaked");
        }
        try (var p=new Survivor(t,profile)) {
            suit(p,true);
            t.assertTrue(Trauma.hp(p,0)==2.5f && Trauma.hp(p,1)==2.25f && Trauma.hp(p,5)==0,"relogin reset debt");
            t.assertTrue(!Trauma.severe(p,0,4.4f) && Trauma.severe(p,0,4.39f)
                    && Math.abs(Trauma.displayedHealth(p)-p.getMaxHealth()*28.75f/61)<.001,"dynamic severe / HUD");
            p.setItemInHand(InteractionHand.MAIN_HAND,FieldMedicine.SPLINT.toStack());
            p.getMainHandItem().use(p.level(),p,InteractionHand.MAIN_HAND);
            t.assertTrue(Trauma.hp(p,5)==1 && Care.remaining(p,5)==3,"splint used temporary floor");
            float sum=Trauma.hp(p,0)+Trauma.hp(p,1);
            MobEffects.HEAL.value().applyInstantenousEffect(null,null,p,0,1);
            t.assertTrue(Trauma.hp(p,0)+Trauma.hp(p,1)==sum+4 && Trauma.hp(p,5)==1,"potion budget");
            p.getInventory().setItem(SLOT,Trauma.BANDAGE.toStack());
            t.assertTrue(Care.apply(p,2,SLOT) && Care.remaining(p,2)>0,"bandage ignored temporary deficit");
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void wornPotentialTransferAndRemains(GameTestHelper t) {
        try (var pressure=new DelveBattlePressure(t.getLevel()); var p=new Survivor(t)) {
            var at=new BlockPos(6,2,6);
            t.setBlock(at.below(),Blocks.STONE);
            var start=t.absolutePos(at).getBottomCenter();
            p.setPos(start);
            p.getInventory().setItem(SLOT,Potential.CRYSTAL.toStack());
            pay(t,p,0);
            suit(p,true);
            PlayerState.vitals(p).putFloat("hp_head",7);
            var server=t.getLevel().getServer();
            for (var level:List.of(server.getLevel(Level.NETHER),t.getLevel())) {
                p.teleportTo(level,start.x,start.y,start.z,0,0);
                p.hasChangedDimension();
                t.assertTrue(p.level()==level && Trauma.hp(p,0)==7 && Trauma.max(p,0)==12,"dimension changed wound");
            }
            p.setOnGround(true);
            p.kill();
            p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            var next=p.connection.player;
            t.assertTrue(next!=p && next.getInventory().isEmpty() && Trauma.hp(next,0)==9 && Trauma.max(next,0)==9,
                    "respawn lost permanent point or kept temporary bonus");
            next.setPos(start);
            PlayerState.vitals(next).putFloat("hp_head",5);
            server.getCommands().performPrefixedCommand(next.createCommandSourceStack(),"remains swap 1 0");
            t.assertTrue(next.getInventory().armor.stream().allMatch(Equipment::isEquipment)
                    && Trauma.hp(next,0)==8 && Trauma.max(next,0)==12 && Potential.permanent(next,0)==1,
                    "recovery duplicated or dropped health");
        }
        t.succeed();
    }

    private static void waitOut(ServerPlayer p) {
        for (int i=0;i<10;i++) p.getCooldowns().tick();
    }

    private static void pay(GameTestHelper t,ServerPlayer p,int part) {
        int before=p.getInventory().countItem(Potential.CRYSTAL.get());
        int prior=Potential.permanent(p,part);
        var quote=AllocationRequest.capture(p,part,Potential.slot(p));
        t.assertTrue(quote.handle(p) && Potential.permanent(p,part)==prior+1
                && Potential.revision(p)==quote.revision()+1 && p.getInventory().countItem(Potential.CRYSTAL.get())==before-quote.cost(),
                "allocation failed or not conserved "+part+" @"+Potential.spent(p));
        waitOut(p);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void realMealsAndSharedLimits(GameTestHelper t) {
        try (var p=new Survivor(t)) {
            for (var item : List.of(Items.APPLE,Items.BREAD,Items.CARROT,Items.BAKED_POTATO))
                p.eatStack(t,item.getDefaultInstance());
            var renamed=Items.APPLE.getDefaultInstance();
            renamed.set(DataComponents.CUSTOM_NAME,Component.literal("second apple"));
            p.eatStack(t,renamed);
            var forged=Items.STICK.getDefaultInstance();
            forged.set(DataComponents.FOOD,Items.APPLE.components().get(DataComponents.FOOD));
            p.eatStack(t,forged);
            p.setGameMode(GameType.CREATIVE);
            p.eatStack(t,Items.COOKED_BEEF.getDefaultInstance());
            p.setGameMode(GameType.SURVIVAL);
            t.assertTrue(Potential.foodCount(p)==4 && Potential.spent(p)==0,"duplicate, forged or creative food counted");
            p.eatStack(t,CampKitchen.SOUP.toStack());
            t.assertTrue(Potential.foodCount(p)==5 && Potential.spent(p)==1 && p.getMainHandItem().is(Items.BOWL)
                    && Potential.pending(p)==0,"soup conversion or fifth meal");
            p.getInventory().setItem(SLOT,Potential.CRYSTAL.toStack(32));
            for (int i=0;i<5;i++) pay(t,p,i);
            t.assertTrue(Potential.stage(p)==0 && Potential.spent(p)==6 && !AllocationRequest.capture(p,4,SLOT).handle(p),
                    "food and crystals did not share first cap");
            for (var item : List.of(Items.COOKED_BEEF,Items.MELON_SLICE,Items.BEETROOT,Items.COOKED_COD))
                p.eatStack(t,item.getDefaultInstance());
            t.setBlock(2,0,3,Blocks.STONE);
            t.setBlock(2,1,3,Blocks.CAKE);
            var pos=t.absolutePos(new BlockPos(2,1,3));
            for (int bite=0;bite<2;bite++) {
                p.getFoodData().setFoodLevel(4);
                var hit=new BlockHitResult(pos.getCenter(),Direction.UP,pos,false);
                t.assertTrue(p.level().getBlockState(pos).useWithoutItem(p.level(),p,hit).consumesAction(),"cake rejected");
            }
            t.assertTrue(Potential.foodCount(p)==10 && Potential.spent(p)==6 && Potential.pending(p)==1,
                    "cake deduplication or bank");
            var display=PlayerState.snapshot(p);
            var stats=display.getCompound("potential");
            t.assertTrue(stats.getAllKeys().equals(Set.of("parts","foodCount","pending","revision","cost","mealPoints")) && stats.getInt("mealPoints")==0 && stats.getInt("cost")==1
                    && stats.getInt("foodCount")==10 && stats.getInt("pending")==1
                    && display.getIntArray("temporary").length==6 && !display.getCompound("vitals").contains("hp_debt")
                    && !display.getCompound("vitals").contains("hp_temporary") && !display.toString().contains("minecraft:apple"),
                    "private food ledger or health history leaked to HUD");
            PlayerState.setPerk(p,"potential",1);
            t.assertTrue(Potential.spent(p)==7 && Potential.pending(p)==0,"stage change did not redeem bank");
            Potential.redeem(p);
            for (int cap : List.of(12,24)) {
                while (Potential.spent(p)<cap) pay(t,p,5);
                t.assertTrue(Potential.spent(p)==cap && !AllocationRequest.capture(p,5,SLOT).handle(p),"ignored cap "+cap);
                PlayerState.setPerk(p,"potential",Potential.stage(p)+1);
            }
            pay(t,p,5);
            t.assertTrue(Potential.spent(p)==25 && Potential.limit(Potential.stage(p))==Long.MAX_VALUE
                    && p.getInventory().getItem(SLOT).getCount()==8,"mastery or food double redemption");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void quoteIdentityAndSafety(GameTestHelper t) {
        try (var p=new Survivor(t)) {
            var inv=p.getInventory();
            inv.setItem(SLOT,Potential.CRYSTAL.toStack(2));
            var original=AllocationRequest.capture(p,1,SLOT);
            for (int wrong : new int[]{-1,36,39,41,Integer.MAX_VALUE})
                t.assertTrue(!new AllocationRequest(1,wrong,2,original.life(),original.revision(),original.cost()).handle(p),"slot "+wrong);
            for (int wrong : new int[]{-1,6,Integer.MAX_VALUE})
                t.assertTrue(!AllocationRequest.capture(p,wrong,SLOT).handle(p),"part "+wrong);
            inv.setItem(SLOT,new ItemStack(Items.AMETHYST_SHARD,2));
            inv.setItem(17,Potential.CRYSTAL.toStack());
            t.assertTrue(!original.handle(p),"wrong stack borrowed another crystal");
            inv.setItem(SLOT,Potential.CRYSTAL.toStack(3));
            t.assertTrue(!original.handle(p),"quote ignored changed count");
            inv.setItem(SLOT,Potential.CRYSTAL.toStack(2));
            p.inventoryMenu.setCarried(Items.STRING.getDefaultInstance());
            t.assertTrue(!original.handle(p),"occupied cursor");
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
            var vitals=PlayerState.vitals(p);
            vitals.putFloat("hp_chest",6);
            t.assertTrue(original.handle(p) && inv.getItem(SLOT).getCount()==1 && Trauma.hp(p,1)==6
                    && Trauma.max(p,1)==13 && !AllocationRequest.capture(p,2,SLOT).handle(p),"wound healed or cooldown");
            inv.getItem(SLOT).grow(1);
            waitOut(p);
            t.assertTrue(!original.handle(p) && Potential.spent(p)==1 && inv.getItem(SLOT).getCount()==2,
                    "replay after replenishing stack");
            inv.setItem(Inventory.SLOT_OFFHAND,Potential.CRYSTAL.toStack());
            pay(t,p,0);
            t.assertTrue(Trauma.hp(p,0)==9 && p.getOffhandItem().isEmpty(),"full head did not grow or offhand ignored");
            PlayerState.setPerk(p,"potential",3);
            var ledger=PlayerState.permanent(p).getCompound("potential");
            ledger.putIntArray("parts",new int[]{Integer.MAX_VALUE,Integer.MIN_VALUE,Potential.SAFE_PART-1,0,0,0});
            t.assertTrue(!AllocationRequest.capture(p,0,SLOT).handle(p) && Potential.permanent(p,1)==0,"numeric guard");
            inv.setItem(SLOT,Potential.CRYSTAL.toStack(64));
            pay(t,p,2);
            t.assertTrue(Potential.spent(p)==2L*Potential.SAFE_PART && !AllocationRequest.capture(p,2,SLOT).handle(p),
                    "unsafe part overflow");
            ledger.putLong("revision",Long.MAX_VALUE);
            t.assertTrue(!AllocationRequest.capture(p,5,SLOT).handle(p),"revision wrapped");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void oneStackAndQuotedPrice(GameTestHelper t) {
        try (var p=new Survivor(t)) {
            PlayerState.setPerk(p,"potential",3);
            Potential.revision(p);
            PlayerState.permanent(p).getCompound("potential").putIntArray("parts",new int[]{6,6,6,6,6,6});
            var inv=p.getInventory();
            inv.setItem(inv.selected,Potential.CRYSTAL.toStack(2));
            inv.setItem(SLOT,Potential.CRYSTAL.toStack(2));
            t.assertTrue(Potential.cost(p)==3 && Potential.slot(p)<0 && !Potential.canAllocate(p,0)
                    && !AllocationRequest.capture(p,0,SLOT).handle(p),"split inventory spent");
            inv.setItem(SLOT,Potential.CRYSTAL.toStack(5));
            var quote=AllocationRequest.capture(p,0,SLOT);
            t.assertTrue(Potential.slot(p)==SLOT && PlayerState.snapshot(p).getCompound("potential").getInt("cost")==3
                    && !AllocationRequest.capture(p,0,inv.selected).handle(p),"borrowed another stack");
            for (int stale : new int[]{0,2,4,Integer.MAX_VALUE})
                t.assertTrue(!new AllocationRequest(0,SLOT,5,quote.life(),quote.revision(),stale).handle(p),
                        "accepted stale price "+stale);
            t.assertTrue(inv.countItem(Potential.CRYSTAL.get())==7 && quote.handle(p)
                    && inv.getItem(SLOT).getCount()==2 && inv.countItem(Potential.CRYSTAL.get())==4
                    && Potential.permanent(p,0)==7 && !quote.handle(p),"price or replay");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void permanentRelogAndRespawn(GameTestHelper t) {
        GameProfile profile;
        AllocationRequest quoted;
        try (var p=new Survivor(t)) {
            profile=p.getGameProfile();
            p.eatStack(t,Items.APPLE.getDefaultInstance());
            p.getInventory().setItem(SLOT,Potential.CRYSTAL.toStack(2));
            pay(t,p,3);
            quoted=AllocationRequest.capture(p,3,SLOT);
            p.disconnect();
            t.assertTrue(!quoted.handle(p),"offline request accepted");
        }
        try (var p=new Survivor(t,profile)) {
            t.assertTrue(Potential.foodCount(p)==1 && Potential.permanent(p,3)==1 && Trauma.max(p,3)==7
                    && !quoted.handle(p),"relog lost potential or accepted old session");
            var old=AllocationRequest.capture(p,3,SLOT);
            p.getInventory().clearContent();
            PlayerState.vitals(p).putFloat("hp_right_arm",1);
            p.kill();
            p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            var next=p.connection.player;
            next.getInventory().setItem(SLOT,Potential.CRYSTAL.toStack());
            t.assertTrue(next!=p && !old.handle(next) && !old.handle(p) && Potential.foodCount(next)==1
                    && Trauma.hp(next,3)==7 && Potential.permanent(next,3)==1,"life identity or permanent data lost");
            pay(t,next,3);
        }
        t.succeed();
    }
}
