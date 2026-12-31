package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.remains.Remains;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AetherAmuletTests {
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,path);
    }

    private static double penalty(ServerPlayer p) {
        var modifier=p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(id("pack_load"));
        return modifier==null ? 0 : modifier.amount();
    }

    private static ItemStack packed(ItemStack bag,int stacks) {
        var cargo=IntStream.range(0,stacks).mapToObj(i -> new ItemStack(Items.COBBLESTONE,64)).toList();
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(cargo));
        return bag;
    }

    private static AccessoriesMenu open(ServerPlayer p,boolean pack) {
        var menu=new AccessoriesMenu(1,p.getInventory(),pack);
        p.containerMenu=menu;
        return menu;
    }

    private static void click(ServerPlayer p,int slot) {
        var menu=(AccessoriesMenu)p.containerMenu;
        menu.clickMenuButton(p,menu.request(slot,0));
    }

    private static CraftingInput recipe(ItemStack crystal, ItemStack thread) {
        var gap=ItemStack.EMPTY;
        return CraftingInput.of(3,3,List.of(new ItemStack(Items.STRING),gap,thread,
                gap,crystal,gap, gap,new ItemStack(Items.GOLD_INGOT),gap));
    }

    private static ItemStack detachedBinding(ItemStack material) {
        var armor=Equipment.assemble(Fittings.core("copper_chestplate"),new ItemStack(Items.STICK),material);
        return Equipment.parts(armor).get(2);
    }

    @GameTest(template="empty",batch="aether_amulets")
    public static void crystalAndNeckOnly(GameTestHelper test) {
        var world=test.getLevel();
        var crystal=Materials.AETHER_CRYSTAL.toStack();
        var thread=new ItemStack(Items.STRING);
        var input=recipe(crystal,thread);
        var holder=world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,world).orElseThrow();
        var result=holder.value().assemble(input,world.registryAccess());
        test.assertTrue(holder.id().equals(id("accessories/aether_amulet")) && result.is(AETHER_AMULET.get())
                && result.getCount()==1 && capacity(result)==0 && !accepts(result),"incorrect amulet recipe or storage");
        for (int slot=0;slot<SIZE;slot++) test.assertTrue(valid(result,slot)==(slot==2),"equipped in slot "+slot);
        crystal.set(DataComponents.CUSTOM_NAME,Component.literal("Kept lining"));
        test.assertTrue(!holder.value().matches(recipe(crystal,thread),world),"consumed customized lining");
        thread.set(DataComponents.CUSTOM_NAME,Component.literal("Kept binding"));
        test.assertTrue(!holder.value().matches(recipe(Materials.AETHER_CRYSTAL.toStack(),thread),world),
                "consumed customized binding");
        test.succeed();
    }

    @GameTest(template="empty",batch="aether_amulets")
    public static void onlyRawCrystalAndString(GameTestHelper test) {
        var world=test.getLevel();
        var crystal=Materials.AETHER_CRYSTAL.toStack();
        var thread=new ItemStack(Items.STRING);
        var input=recipe(crystal.copyWithCount(8),thread.copyWithCount(5));
        var holder=world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,world).orElseThrow();
        test.assertTrue(holder.id().equals(id("accessories/aether_amulet")),"raw materials must work in stacks");
        var amulet=holder.value();
        // Isolate growth and enchantment data from durability, so checking damage alone cannot pass.
        for (String field : List.of("practice","keen","resilient","reinforcement")) {
            var grown=crystal.copy();
            var progress=new CompoundTag();
            progress.putInt(field,1);
            CustomData.update(DataComponents.CUSTOM_DATA,grown,tag -> tag.put(TheAncientSouls.MOD_ID+":honing",progress));
            test.assertTrue(!amulet.matches(recipe(grown,thread),world),"accepted crystal with "+field);
        }
        var enchanted=crystal.copy();
        enchanted.enchant(world.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS),1);
        test.assertTrue(!amulet.matches(recipe(enchanted,thread),world),"accepted an enchanted crystal");
        for (var material : List.of(crystal,thread)) {
            var detached=detachedBinding(material);
            test.assertTrue(detached.isDamageableItem(),"fixture did not detach a binding");
            for (int damage : new int[]{0,1,detached.getMaxDamage()}) {
                detached.setDamageValue(damage);
                var grid=detached.is(Items.STRING) ? recipe(crystal,detached) : recipe(detached,thread);
                test.assertTrue(!amulet.matches(grid,world),"accepted detached "+material+" at damage "+damage);
            }
        }
        test.succeed();
    }

    private static void checkBindings(GameTestHelper test,String name,Item... grid) {
        var world=test.getLevel();
        var stacks=Arrays.stream(grid).map(item -> item==Items.AIR ? ItemStack.EMPTY : new ItemStack(item,4)).toList();
        var input=CraftingInput.of(3,grid.length/3,stacks);
        var holder=world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,world).orElseThrow();
        test.assertTrue(holder.id().equals(id("accessories/"+name)),name+" rejected ordinary materials");
        for (int i=0;i<grid.length;i++) {
            if (grid[i]!=Items.STRING && grid[i]!=Items.LEATHER) continue;
            var changed=new ArrayList<>(stacks);
            changed.set(i,detachedBinding(grid[i].getDefaultInstance()));
            test.assertTrue(!holder.value().matches(CraftingInput.of(3,grid.length/3,changed),world),
                    name+" accepted a reusable part at slot "+i);
        }
    }

    @GameTest(template="empty",batch="aether_amulets")
    public static void reusableBindingsStayOutOfOtherAccessories(GameTestHelper test) {
        Item gap=Items.AIR, thread=Items.STRING, leather=Items.LEATHER;
        for (String old : List.of("travel_pack","frame_pack","pouch_belt")) {
            test.assertTrue(test.getLevel().getRecipeManager().byKey(id("accessories/"+old)).isEmpty(),
                    "a workbench recipe bypassed the assembly template: "+old);
        }
        for (boolean belt : List.of(false,true)) {
            var part=detachedBinding(leather.getDefaultInstance());
            test.assertTrue(assemble(belt,part).isEmpty() && upgrade(assemble(belt,leather.getDefaultInstance()),part).isEmpty(),
                    "reusable binding accepted as storage material");
        }
        checkBindings(test,"wind_amulet", thread,gap,thread, gap,Items.FEATHER,gap, gap,Items.GOLD_INGOT,gap);
        test.succeed();
    }

    @GameTest(template="empty",batch="aether_amulets")
    public static void roundCombinedCargoOnce(GameTestHelper test) {
        var p=new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"amulet"));
        p.setGameMode(GameType.SURVIVAL);
        var inv=p.getInventory();
        inv.clearContent();
        inv.setItem(9,packed(FRAME_PACK.toStack(),4));
        inv.setItem(10,packed(POUCH_BELT.toStack(),1));
        inv.setItem(11,AETHER_AMULET.toStack());
        inv.setItem(12,WIND_AMULET.toStack());
        inv.setItem(13,AETHER_AMULET.toStack());
        var gear=open(p,false);
        click(p,ITEMS+9);
        click(p,ITEMS+10);
        test.assertTrue(!gear.lightened() && gear.mass()==40 && penalty(p)==-.04,"a carried amulet applied");
        click(p,ITEMS+11);
        test.assertTrue(gear.rawMass()==40 && gear.mass()==32 && penalty(p)==0,"wrong equipped weight");
        var pack=open(p,true);
        test.assertTrue(capacity(pack.getSlot(0).getItem())==18 && capacity(pack.getSlot(1).getItem())==4
                && pack.getSlot(2).getItem().isEmpty(),"amulet created a bag or an extra wearable slot");
        p.setItemInHand(InteractionHand.OFF_HAND,packed(TRAVEL_PACK.toStack(),1));
        refresh(p);
        // ceil((32+8+8)*.8) = 39, rounding each bag first would give 40.
        test.assertTrue(pack.rawMass()==48 && pack.mass()==39 && pack.allowance()==36 && penalty(p)==-.03,
                "offhand or rounding changed movement penalty");
        click(p,AccessoriesMenu.PACK);
        test.assertTrue(pack.mass()==32 && penalty(p)==0 && inv.countItem(Items.COBBLESTONE)==64,
                "withdrawal failed to update load");
        click(p,ITEMS);
        test.assertTrue(pack.mass()==39 && penalty(p)==-.03 && inv.countItem(Items.COBBLESTONE)==0,
                "deposit lost weight or duplicated cargo");
        PlayerState.setSkill(p,"gathering",2);
        refresh(p);
        test.assertTrue(pack.allowance()==42 && pack.mass()==39 && penalty(p)==0,"gathering limit not applied");
        gear=open(p,false);
        click(p,ITEMS+12);
        test.assertTrue(!gear.lightened() && gear.mass()==48 && penalty(p)==-.06 && inv.getItem(12).is(AETHER_AMULET.get())
                && p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(id("wind_amulet"))!=null,"amulet swap leaked bonus");
        click(p,ITEMS+12);
        test.assertTrue(gear.mass()==39 && penalty(p)==0
                && p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(id("wind_amulet"))==null,"wind bonus persisted");
        click(p,0);
        test.assertTrue(inv.getItem(0).is(FRAME_PACK.get()) && gear.rawMass()==48 && gear.mass()==39,
                "moving a pack into the hotbar bypassed weight");
        click(p,2);
        test.assertTrue(!gear.lightened() && gear.mass()==48 && penalty(p)==-.06
                && inv.countItem(AETHER_AMULET.get())==2,"removal failed or duplicated amulet");
        test.succeed();
    }

    @GameTest(template="empty",batch="aether_amulets")
    public static void recipeDiscoveryAndGraveSwap(GameTestHelper test) {
        var world=test.getLevel();
        var at=new BlockPos(2,1,2);
        test.setBlock(at.below(),Blocks.STONE);
        var profile=new GameProfile(UUID.randomUUID(),"crystalbearer");
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var p=new ServerPlayer(world.getServer(),world,profile,cookie.clientInformation());
        var connection=new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var players=world.getServer().getPlayerList();
        players.placeNewPlayer(connection,p,cookie);
        try {
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(test.absolutePos(at).getBottomCenter());
            p.getInventory().setItem(9,Materials.AETHER_CRYSTAL.toStack());
            p.inventoryMenu.broadcastChanges();
            test.assertTrue(p.getRecipeBook().contains(id("accessories/aether_amulet")),"amulet recipe stayed locked");
            p.getInventory().setItem(9,packed(FRAME_PACK.toStack(),6));
            p.getInventory().setItem(10,AETHER_AMULET.toStack());
            Accessories.open(p);
            click(p,ITEMS+9);
            click(p,ITEMS+10);
            p.closeContainer();
            var before=saved(p);
            test.assertTrue(penalty(p)==-.03 && p.getInventory().isEmpty(),"unexpected pre-death load");
            p.kill();
            test.assertTrue(saved(p).isEmpty(),"dead owner retained an extra copy");
            p.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            p=p.connection.player;
            p.setPos(test.absolutePos(at).getBottomCenter());
            var graves=p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                    .getList(TheAncientSouls.MOD_ID+":remains",Tag.TAG_COMPOUND);
            test.assertTrue(graves.size()==1 && saved(p).isEmpty() && penalty(p)==0,"pre-recovery load");
            var marker=world.getEntity(graves.getCompound(0).getUUID("Marker"));
            Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p,InteractionHand.MAIN_HAND,marker,Vec3.ZERO));
            test.assertTrue(before.equals(saved(p)) && penalty(p)==-.03 && p.getInventory().isEmpty()
                    && graves.isEmpty(),"grave exchange lost contents, amulet or movement state");
            test.succeed();
        } finally {
            p.disconnect();
            players.remove(p);
        }
    }
}
