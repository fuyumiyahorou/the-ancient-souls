package dev.theancientsouls;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.world.Climate;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.combat.Combat;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.world.item.ProjectileWeaponItem;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.AssemblyMenu;
import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.materials.Materials;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class IntegrationTests {
    @GameTest(template = "empty")
    public static void disassembly(GameTestHelper test) {
        var p = survivor(test);
        var at = new BlockPos(3,1,2);
        test.setBlock(at, Materials.ASSEMBLY_TABLE.get());
        test.setBlock(at.above(), Blocks.GRINDSTONE);
        var inv = p.getInventory();
        inv.selected = 0;
        var sword = Equipment.create("sword","steel");
        sword.hurtAndBreak(12, p, EquipmentSlot.MAINHAND);
        var before = Equipment.parts(sword);
        inv.setItem(9, sword);
        test.useBlock(at, p);
        var menu = (AssemblyMenu)p.containerMenu;
        AssemblyInputs.shift(p, 9);
        test.assertTrue(inv.getItem(9).isEmpty() && Equipment.isEquipment(menu.getSlot(2).getItem()), "not in recovery input");
        test.setBlock(at.above(), Blocks.AIR);
        test.assertTrue(!menu.clickMenuButton(p, menu.confirmationRequest()), "missing grindstone accepted");
        test.assertTrue(Equipment.isEquipment(inv.getItem(9)), "disassembly without adjacent station");
        p.closeContainer();
        test.setBlock(at.above(), Blocks.GRINDSTONE);
        test.useBlock(at, p);
        menu = (AssemblyMenu)p.containerMenu;
        AssemblyInputs.shift(p, 9);
        test.assertTrue(menu.clickMenuButton(p, menu.confirmationRequest()), "could not disassemble");
        p.closeContainer();
        test.assertTrue(ItemStack.matches(inv.getItem(0), before.getFirst()), "lost head properties");
        for (var part : before) test.assertTrue(inv.items.stream().filter(i -> ItemStack.matches(i, part)).count() == 1, "part lost or duplicated");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void anvilCost(GameTestHelper test) {
        var p = survivor(test);
        var sharp = test.getLevel().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
            .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS);
        var blade = Equipment.parts(Equipment.create("sword", "iron")).getFirst();
        blade.enchant(sharp, 6);
        blade.set(net.minecraft.core.component.DataComponents.REPAIR_COST, 63);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        var runes = new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(
                net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        runes.set(sharp, 6);
        net.minecraft.world.item.enchantment.EnchantmentHelper.setEnchantments(book, runes.toImmutable());
        var anvil = new net.minecraft.world.inventory.AnvilMenu(1, p.getInventory());
        p.containerMenu = anvil;
        anvil.getSlot(0).set(blade);
        anvil.getSlot(1).set(book);
        anvil.createResult();
        p.giveExperienceLevels(48);
        var out = anvil.getSlot(2);
        test.assertTrue(out.getItem().getEnchantments().getLevel(sharp) == 7 && !out.mayPickup(p), "bad high-level preview");
        p.giveExperienceLevels(1);
        test.assertTrue(out.mayPickup(p), "level 49 blocked by history or expensive cap");
        out.onTake(p, out.remove(1));
        test.assertTrue(p.experienceLevel == 0 && !anvil.getSlot(0).hasItem() && !anvil.getSlot(1).hasItem(), "incorrect payment");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void auxiliaryWear(GameTestHelper test) {
        var p = survivor(test);
        var sharp = test.getLevel().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
            .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS);
        var head = Equipment.parts(Equipment.create("sword", "steel")).getFirst();
        var fiber = Materials.PLANT_FIBER.toStack();
        fiber.enchant(sharp, 1);
        var weapon = Equipment.assemble(head, new ItemStack(Items.STICK), fiber);
        var initial = Equipment.parts(weapon);
        test.assertTrue(!fiber.isDamageableItem() && initial.get(2).isDamageableItem()
            && weapon.getEnchantments().getLevel(sharp) == 1, "raw material stack mutated");
        weapon.hurtAndBreak(initial.get(2).getMaxDamage(), p, EquipmentSlot.MAINHAND);
        var parts = Equipment.parts(weapon);
        var broken = parts.get(2);
        test.assertTrue(!Equipment.broken(weapon) && Equipment.inactive(broken) && !Equipment.inactive(parts.get(1))
            && weapon.getEnchantments().isEmpty() && broken.isEnchanted(), "losing a binding disabled the weapon or erased its rune");
        var repair = new net.neoforged.neoforge.event.AnvilUpdateEvent(broken, Materials.PLANT_FIBER.toStack(), "", 0, p);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(repair);
        test.assertTrue(!repair.getOutput().isEmpty() && !Equipment.inactive(repair.getOutput()), "binding cannot be repaired");
        parts.set(2, repair.getOutput());
        test.assertTrue(Equipment.withParts(weapon, parts).getEnchantments().getLevel(sharp) == 1, "rune did not return");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void handling(GameTestHelper test) {
        var p = survivor(test);
        var speed = p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);
        double initial = speed.getValue();
        var weapon = Equipment.create("axe", "diamond");
        p.setItemInHand(InteractionHand.MAIN_HAND, weapon);
        var tick = new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p);
        Combat.tick(tick);
        test.assertTrue(speed.getValue() < initial, "no handling penalty");
        PlayerState.setSkill(p, "attack", 18);
        PlayerState.setSkill(p, "gathering", 18);
        Combat.tick(tick);
        test.assertTrue(Math.abs(speed.getValue() - initial) < 0.001, "handling penalty did not clear");
        test.succeed();
    }

    @GameTest(template = "site")
    public static void snowTomb(GameTestHelper test) {
        var p = survivor(test);
        var world = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(12,9,12));
        var origin = anchor.offset(8 - (anchor.getX() & 15), 0, 8 - (anchor.getZ() & 15));
        for (var at : BlockPos.betweenClosed(origin.offset(-3, -3, -3), origin.offset(3, 4, 3)))
            world.setBlock(at, at.getY() < origin.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
        var reg = world.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE);
        for (String name : java.util.List.of("snow_tomb","ruined_foundry","crystal_hollow")) {
            var feature = reg.get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, name));
            test.assertTrue(feature != null, "missing " + name);
            if (name.equals("snow_tomb")) test.assertTrue(feature.place(world, world.getChunkSource().getGenerator(), world.random, origin), "no tomb");
        }
        var cache = origin.north(2);
        test.assertTrue(origin.equals(dev.theancientsouls.landmarks.Landmarks.challengeOrigin(world, cache)), "unmarked cache");
        var barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity) world.getBlockEntity(cache);
        test.assertTrue(barrel.getLootTable() != null, "cache has no loot table");
        p.setPos(origin.east().north().getBottomCenter());
        p.setShiftKeyDown(true);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD, 2));
        var hit = new net.minecraft.world.phys.BlockHitResult(cache.getCenter(), net.minecraft.core.Direction.UP, cache, false);
        for (int i = 0; i < 2; i++)
            dev.theancientsouls.bosses.Bosses.summon(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, cache, hit));
        var guard = test.findOneEntity(EntityType.STRAY);
        test.assertTrue(p.getMainHandItem().getCount() == 1 && Equipment.isEquipment(guard.getMainHandItem()), "duplicate charge or loadout");
        guard.discard();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void freshStart(GameTestHelper test) {
        var p = survivor(test);
        var log = test.absolutePos(new BlockPos(1,1,2));
        test.setBlock(1, 1, 2, Blocks.OAK_LOG);
        test.assertTrue(!p.gameMode.destroyBlock(log) && test.getLevel().getBlockState(log).is(Blocks.OAK_LOG), "empty hand felled a log");
        test.setBlock(3, 0, 2, Blocks.STONE);
        test.setBlock(3, 1, 2, Blocks.GRAVEL);
        var gravel = test.absolutePos(new BlockPos(3,1,2));
        test.assertTrue(p.gameMode.destroyBlock(gravel), "cannot break gravel");
        var loot = test.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(gravel).inflate(.5));
        test.assertTrue(loot.stream().anyMatch(i -> i.getItem().is(Materials.STONE_BLANK.get())) &&
            loot.stream().noneMatch(i -> i.getItem().is(Items.GRAVEL)), "reusable substrate or no stone");
        var blank = Materials.STONE_BLANK.toStack();
        var blade = craft(test, 1, 1, blank);
        var pick = craft(test, 2, 1, blank, blank);
        var sword = craft(test, 1, 2, blank, blank);
        test.assertTrue(blade.is(Equipment.parts(Equipment.create("axe","stone")).getFirst().getItem())
            && pick.is(Equipment.parts(Equipment.create("pickaxe","stone")).getFirst().getItem())
            && sword.is(Equipment.parts(Equipment.create("sword","stone")).getFirst().getItem()), "wrong part recipe");
        var stick = new ItemStack(Items.STICK);
        var tie = Materials.PLANT_FIBER.toStack();
        test.assertTrue(craft(test, 2, 2, blank, stick, tie, ItemStack.EMPTY).is(Materials.ASSEMBLY_TABLE.get().asItem()), "2x2 workbench recipe");
        p.setItemInHand(InteractionHand.MAIN_HAND, Equipment.assemble(blade, stick, tie));
        test.assertTrue(p.gameMode.destroyBlock(log), "assembled axe could not fell a log");
        test.succeed();
    }

    private static ItemStack craft(GameTestHelper test, int w, int h, ItemStack... stacks) {
        var input = net.minecraft.world.item.crafting.CraftingInput.of(w, h, java.util.List.of(stacks));
        var recipe = test.getLevel().getRecipeManager().getRecipeFor(
            net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, test.getLevel()).orElseThrow().value();
        return recipe.assemble(input, test.getLevel().registryAccess());
    }

    @GameTest(template = "empty")
    public static void caveHunter(GameTestHelper test) {
        var p = survivor(test);
        var beast = dev.theancientsouls.ecology.RockBeast.TYPE.get().create(test.getLevel());
        beast.setPos(p.position().add(1, 0, 0));
        test.getLevel().addFreshEntity(beast);
        test.assertTrue(beast.getPersistentData().getBoolean(dev.theancientsouls.ecology.Elites.ELITE), "creature lost elite marker");
        p.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("pickaxe","stone"));
        var before = beast.getHealth();
        beast.hurt(p.damageSources().playerAttack(p), 4);
        var data = new net.minecraft.nbt.CompoundTag();
        beast.addAdditionalSaveData(data);
        test.assertTrue(data.getBoolean("ShellCracked") && before - beast.getHealth() > 4, "pick did not crack shell");
        beast.discard();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void waystoneFees(GameTestHelper test) {
        var p = survivor(test);
        p.giveExperienceLevels(3);
        PlayerState.setSouls(p, 8);
        for (var x : new int[]{1,3}) {
            test.setBlock(x,0,2,Blocks.STONE);
            test.setBlock(x,1,2,Travel.WAYSTONE.get());
            var at = test.absolutePos(new BlockPos(x,1,2));
            var hit = new net.minecraft.world.phys.BlockHitResult(at.getCenter(), net.minecraft.core.Direction.UP, at, false);
            Travel.interact(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, at, hit));
            if (x == 1) p.closeContainer();
        }
        var menu = p.containerMenu;
        test.assertTrue(menu != p.inventoryMenu && menu.getSlot(0).getItem().is(Items.ENDER_PEARL), "waystone missing");
        menu.clicked(0, 0, ClickType.PICKUP, p);
        menu.clicked(22, 0, ClickType.PICKUP, p);
        menu.clicked(22, 0, ClickType.PICKUP, p);
        test.assertTrue(p.experienceLevel == 2 && PlayerState.souls(p) == 8, "incorrect teleport payment");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void ledger(GameTestHelper test) {
        var p = survivor(test);
        var inv = p.getInventory();
        inv.selected = 0;
        inv.setItem(0, Enchanting.LEDGER.toStack());
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        var registry = test.getLevel().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var runes = new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(
                net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
        runes.set(registry.getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 3);
        runes.set(registry.getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING), 2);
        net.minecraft.world.item.enchantment.EnchantmentHelper.setEnchantments(book, runes.toImmutable());
        inv.setItem(40, book);
        dev.theancientsouls.enchant.Ledger.use(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
        var menu = (dev.theancientsouls.enchant.Ledger)p.containerMenu;
        test.assertTrue(p.getOffhandItem().isEmpty() && menu.getSlot(1).hasItem(), "multi-entry book not split");
        for (int i=1; i<36; i++) inv.setItem(i, new ItemStack(Items.DIRT,64));
        inv.setItem(40, new ItemStack(Items.BOOK, 2));
        menu.clickMenuButton(p, menu.request(0));
        test.assertTrue(p.getOffhandItem().getCount() == 2 && menu.getSlot(1).hasItem(), "full bag lost a page");
        inv.setItem(1, ItemStack.EMPTY);
        menu.clickMenuButton(p, menu.request(0));
        menu.clickMenuButton(p, menu.request(0));
        test.assertTrue(inv.getItem(1).is(Items.ENCHANTED_BOOK) && p.getOffhandItem().is(Items.ENCHANTED_BOOK)
            && !menu.getSlot(0).hasItem(), "book or page missing");
        p.closeContainer();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void soulPickup(GameTestHelper test) {
        var p = survivor(test);
        var cow = EntityType.COW.create(test.getLevel());
        cow.setPos(p.position());
        test.getLevel().addFreshEntity(cow);
        cow.hurt(cow.damageSources().fellOutOfWorld(), 1000);
        dev.theancientsouls.souls.SoulOrb.drop(test.getLevel(), p.position().add(0,0.4,0), 8);
        var orb = test.findOneEntity(dev.theancientsouls.souls.Souls.ORB.get());
        orb.tick();
        orb.tick();
        test.assertTrue(orb.isRemoved() && PlayerState.souls(p) == 9 && p.experienceLevel == 0,
            "environmental death, merge or collection failed");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void armorSwap(GameTestHelper test) {
        var p = survivor(test);
        var armor = Equipment.assemble(Fittings.core("iron_chestplate"), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        p.setItemInHand(InteractionHand.MAIN_HAND, armor);
        armor.hurtAndBreak(5000, p, EquipmentSlot.MAINHAND);
        test.assertTrue(Equipment.broken(armor), "chestplate did not break");
        p.setShiftKeyDown(true);
        p.setItemInHand(InteractionHand.OFF_HAND, Fittings.core("diamond_chestplate"));
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
        var old = p.getOffhandItem();
        test.assertTrue(old.is(Fittings.core("iron_chestplate").getItem()) && old.getDamageValue() == old.getMaxDamage(),
            "broken core lost on swap");
        test.assertTrue(!Equipment.broken(p.getMainHandItem()) && Equipment.parts(p.getMainHandItem()).getFirst()
                .is(Fittings.core("diamond_chestplate").getItem()), "new core not fitted");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void enchantmentLayout(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS);
        var smite = registry.getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SMITE);
        var parts = Equipment.parts(Equipment.create("sword", "iron"));
        var blade = parts.getFirst();
        blade.enchant(sharp, 2);
        test.assertTrue(dev.theancientsouls.enchant.EnchantmentGrid.save(blade, java.util.Map.of(sharp, 39)), "L shape");
        test.assertTrue(!dev.theancientsouls.enchant.EnchantmentGrid.save(blade, java.util.Map.of(sharp, 7)), "incomplete piece");
        var copy = ItemStack.parse(test.getLevel().registryAccess(), blade.save(test.getLevel().registryAccess())).orElseThrow();
        test.assertTrue(dev.theancientsouls.enchant.EnchantmentGrid.layout(copy, copy.getEnchantments()).get(sharp) == 39, "layout lost");
        var shaft = parts.get(1);
        shaft.enchant(sharp, 2);
        var binding = parts.get(2);
        binding.enchant(sharp, 3);
        var result = Equipment.assemble(copy, shaft, binding);
        test.assertTrue(!result.isEmpty() && result.getEnchantments().getLevel(sharp) == 4, "2+2+3 must yield 4");
        test.assertTrue(Equipment.parts(result).getFirst().getEnchantments().getLevel(sharp) == 2, "wrote through to blade");
        var other = new ItemStack(Items.LEATHER);
        other.enchant(smite, 1);
        test.assertTrue(!Equipment.assemble(copy, shaft, other).isEmpty(), "sharpness must allow one slayer");
        var second = parts.get(1).copy();
        second.enchant(registry.getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.BANE_OF_ARTHROPODS), 1);
        test.assertTrue(Equipment.assemble(copy, second, other).isEmpty(), "conflicting slayers on separate parts");
        test.succeed();
    }

    /** The stock test player hardcodes creative mode, even after setGameMode. */
    private static net.minecraft.server.level.ServerPlayer survivor(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "tas-" + java.util.UUID.randomUUID().toString().substring(0, 8));
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var p = new net.minecraft.server.level.ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        p.setPos(test.absolutePos(new BlockPos(2,1,2)).getCenter());
        p.getInventory().clearContent();
        return p;
    }

    @GameTest(template = "empty")
    public static void assembly(GameTestHelper test) {
        var p = survivor(test);
        var station = new BlockPos(3,1,2);
        test.setBlock(station, Materials.ASSEMBLY_TABLE.get());
        var inventory = p.getInventory();
        inventory.selected = 0;
        inventory.setItem(9, Equipment.parts(Equipment.create("axe","stone")).getFirst());
        inventory.setItem(10, new ItemStack(Items.STICK, 2));
        inventory.setItem(11, Materials.PLANT_FIBER.toStack());
        test.useBlock(station, p);
        test.assertTrue(p.containerMenu instanceof AssemblyMenu, "no assembly menu");
        var menu = (AssemblyMenu)p.containerMenu;
        AssemblyInputs.shift(p, 9, 10, 11);
        test.assertTrue(Equipment.isEquipment(menu.getSlot(6).getItem()) && Equipment.isHead(menu.getSlot(2).getItem())
                && inventory.getItem(9).isEmpty(), "preview consumed or duplicated a part");
        int stale = menu.confirmationRequest();
        AssemblyInputs.transfer(p, 4, 11);
        inventory.setItem(12, new ItemStack(Items.COAL));
        AssemblyInputs.transfer(p, 12, 4);
        test.assertTrue(!menu.getSlot(4).hasItem() && inventory.getItem(12).is(Items.COAL)
                && !menu.clickMenuButton(p, stale), "accepted changed parts");
        test.assertTrue(Equipment.isHead(menu.getSlot(2).getItem()) && menu.getSlot(3).getItem().getCount() == 2,
                "stale preview consumed materials");
        AssemblyInputs.transfer(p, 11, 4);
        int request = menu.confirmationRequest();
        test.assertTrue(menu.clickMenuButton(p, request) && !menu.clickMenuButton(p, request), "confirmation replay");
        p.closeContainer();
        test.assertTrue(Equipment.isEquipment(inventory.getItem(0)) && inventory.getItem(10).getCount() == 1
            && inventory.getItem(9).isEmpty() && inventory.getItem(11).isEmpty() && inventory.getItem(12).is(Items.COAL),
            "assembly is not atomic");
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 150)
    public static void limbDamage(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> checkFall(test, p));
    }

    private static void checkFall(GameTestHelper test, net.minecraft.server.level.ServerPlayer p) {
        test.assertTrue(p.hurt(p.damageSources().fall(), 5), "fall was ignored");
        float lost = 0;
        for (int i = 0; i < dev.theancientsouls.trauma.Trauma.count(); i++) {
            float difference = dev.theancientsouls.trauma.Trauma.max(i) - dev.theancientsouls.trauma.Trauma.hp(p, i);
            test.assertTrue(i < 4 ? difference == 0 : difference > 0, "wrong limb");
            lost += difference;
        }
        test.assertTrue(Math.abs(lost - 5) < 0.01 && p.isAlive(), "damage counted twice");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void deathSnapshot(GameTestHelper test) {
        // Invoke the ordinary death and recovery handlers with a server-side connected mock.
        var p = survivor(test);
        test.setBlock(2, 0, 2, Blocks.STONE);
        p.setPos(test.absolutePos(new BlockPos(2,1,2)).getCenter());
        var inventory = p.getInventory();
        inventory.clearContent();
        inventory.selected = 3;
        var first = Equipment.create("sword", "steel");
        inventory.setItem(3, first.copy());
        inventory.setItem(40, new ItemStack(Items.COAL, 25));
        PlayerState.setSkill(p, "attack", 7);
        PlayerState.setSouls(p, 20);
        dev.theancientsouls.remains.Remains.death(new net.neoforged.neoforge.event.entity.living.LivingDeathEvent(p, p.damageSources().generic()));
        test.assertTrue(PlayerState.souls(p) == 0 && inventory.isEmpty(), "snapshot did not take ownership");
        var marker = test.findOneEntity(EntityType.ARMOR_STAND);
        PlayerState.addSouls(p, 5);
        inventory.selected = 0;
        for (int i = 0; i < 36; ++i) inventory.setItem(i, new ItemStack(Items.DIRT, 64));
        var event = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteractSpecific(
            p, net.minecraft.world.InteractionHand.MAIN_HAND, marker, net.minecraft.world.phys.Vec3.ZERO);
        dev.theancientsouls.remains.Remains.interact(event);
        test.assertTrue(inventory.selected == 3 && ItemStack.matches(first, p.getMainHandItem()), "wrong hotbar slot or gear");
        test.assertTrue(p.getOffhandItem().getCount() == 25 && p.getOffhandItem().is(Items.COAL), "wrong offhand");
        test.assertTrue(PlayerState.souls(p) == 25 && PlayerState.skill(p,"attack") == 7, "progress rollback");
        dev.theancientsouls.remains.Remains.interact(event);
        test.assertTrue(PlayerState.souls(p) == 25 && inventory.selected == 3, "double recovery");
        marker.discard();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void materialAndTime(GameTestHelper test) {
        for (var modId : System.getProperty("the_ancient_souls.expectedMods", "").split(","))
            test.assertTrue(modId.isEmpty() || net.neoforged.fml.ModList.get().isLoaded(modId), "Missing " + modId);
        var result = dev.theancientsouls.performance.Timings.from(new long[]{0,1_000_000L,3_000_000L});
        test.assertTrue(result.count() == 2 && result.medianMs() == 2 && result.p95Ms() == 3, "bad timing percentiles");
        test.assertTrue(Climate.seasonAt(63*24000L, 0.1f) == Climate.Season.LONG_WINTER, "cold season");
        test.assertTrue(dev.theancientsouls.food.Food.yieldPercent(Climate.Season.WINTER) == 80, "winter crops");
        test.assertTrue(Survival.nextTemperature(37, -20) < 37 && Survival.nextTemperature(37, 50) > 37, "thermoregulation");
        var plate = Equipment.assemble(Fittings.core("frost_iron_chestplate"), new ItemStack(Items.STICK),
                dev.theancientsouls.bosses.Bosses.FROST.toStack());
        test.assertTrue(Equipment.parts(plate).get(2).is(dev.theancientsouls.bosses.Bosses.FROST.get()), "lost lining");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void seasonsAndTravel(GameTestHelper test) {
        test.assertTrue(Climate.dayAt(0) == 1 && Climate.dayAt(112 * 24000L - 1) == 112, "year boundaries");
        test.assertTrue(Climate.dayAt(112 * 24000L) == 1, "wrap year");
        test.assertTrue(Travel.cost(BlockPos.ZERO, new BlockPos(600, 155, 800)) == 1, "1000 exact");
        test.assertTrue(Travel.cost(BlockPos.ZERO, new BlockPos(601, 0, 800)) == 2, "round up");
        test.assertTrue(Travel.cost(BlockPos.ZERO, new BlockPos(28_000_000,0,0)) == 5, "distance cap");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void healthAndBalance(GameTestHelper test) {
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        PlayerState.vitals(p).putFloat("water", 18);
        Survival.drink(p, 4);
        test.assertTrue(Survival.water(p) == 20, "hydration cap");
        test.assertTrue(Combat.heavyCost(0) == 20 && Combat.heavyCost(13) == 30, "stamina limits");
        test.assertTrue(Enchanting.combine(2,2,3) == 4 && Enchanting.combine(5,5,5,5) == 7, "enchant carries");
        test.assertTrue(Enchanting.combine(1,3,2) == 3, "no false upgrade");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void replacementPolicy(GameTestHelper test) {
        var recipes = test.getLevel().getRecipeManager();
        var registry = test.getLevel().registryAccess();
        var bowResult = recipes.byKey(ResourceLocation.withDefaultNamespace("bow")).orElseThrow().value().getResultItem(registry);
        test.assertTrue(Fittings.isCore(bowResult), "bow recipe must make a part");
        var dispenser = recipes.byKey(ResourceLocation.withDefaultNamespace("dispenser")).orElseThrow();
        test.assertTrue(dispenser.value().getIngredients().stream().anyMatch(i -> i.test(bowResult)), "dispenser cannot be made from bow part");
        test.assertTrue(recipes.byKey(ResourceLocation.withDefaultNamespace("iron_sword")).isEmpty(), "vanilla sword recipe still active");
        test.assertTrue(recipes.byKey(ResourceLocation.withDefaultNamespace("dispenser")).isPresent(), "missing dispenser");
        test.assertTrue(GearPolicy.disabled(Items.IRON_SWORD.getDefaultInstance()) && !GearPolicy.disabled(Items.ELYTRA.getDefaultInstance()), "elytra exception");
        test.assertTrue(Equipment.isHead(GearPolicy.replacement(Items.DIAMOND_AXE.getDefaultInstance())), "loot conversion");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void skeletonGear(GameTestHelper test) {
        var bow = Equipment.assemble(Fittings.core("bow"), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        var skeleton = EntityType.SKELETON.create(test.getLevel());
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, Items.BOW.getDefaultInstance());
        skeleton.setPos(test.absolutePos(new BlockPos(2,1,2)).getCenter());
        test.getLevel().addFreshEntity(skeleton);
        ItemStack held = skeleton.getMainHandItem();
        test.assertTrue(held.is(bow.getItem()) && GearPolicy.generated(held), "skeleton loadout");
        test.assertTrue(skeleton.canFireProjectileWeapon((ProjectileWeaponItem)held.getItem()), "bow AI");
        var target = EntityType.COW.create(test.getLevel());
        target.setPos(skeleton.position().add(0,0,2));
        skeleton.performRangedAttack(target, 1);
        var arrows = test.getLevel().getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class,
                skeleton.getBoundingBox().inflate(2), a -> a.getOwner() == skeleton);
        test.assertTrue(arrows.size() == 1, "skeleton did not shoot its modular bow");
        arrows.getFirst().discard();
        var dropped = new net.minecraft.world.entity.item.ItemEntity(test.getLevel(), skeleton.getX(), skeleton.getY(), skeleton.getZ(), held.copy());
        test.getLevel().addFreshEntity(dropped);
        test.assertTrue(!Equipment.isEquipment(dropped.getItem()) && !dropped.getItem().isEmpty(), "generated weapon escaped via item swap");
        dropped.discard();
        bow.hurtAndBreak(1000, skeleton, EquipmentSlot.MAINHAND);
        test.assertTrue(!bow.isEmpty() && Equipment.broken(bow), "worn core was lost");
        skeleton.discard();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void startingTools(GameTestHelper test) {
        ItemStack axe = Equipment.create("axe", "stone");
        var parts = Equipment.parts(axe);
        test.assertTrue(parts.size() == 3, "assembly is missing parts");
        var basic = Equipment.assemble(parts.getFirst(), Items.STICK.getDefaultInstance(), Materials.PLANT_FIBER.toStack());
        test.assertTrue(Equipment.level(basic) == 1, "a fresh character must be able to use the starting axe");
        test.assertTrue(basic.getDestroySpeed(Blocks.OAK_LOG.defaultBlockState()) > 1, "cannot cut logs");
        var pick = Equipment.create("pickaxe", "iron");
        test.assertTrue(pick.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState()), "iron pick cannot mine diamond");
        test.assertTrue(pick.isCorrectToolForDrops(Materials.FROST_IRON_ORE.get().defaultBlockState()), "ore tag missing");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void skillAndInventory(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        PlayerState.addSouls(player, 80);
        PlayerState.setSkill(player, "attack", 20);
        var stack = Equipment.create("axe","iron");
        int level = Equipment.level(stack);
        test.assertTrue(Equipment.deficit(player, stack) == level - 1, "must use greater deficit");
        PlayerState.setSkill(player, "gathering", level);
        test.assertTrue(Equipment.deficit(player, stack) == 0, "skills should be sufficient");
        test.assertTrue(PlayerState.souls(player) == 80 && player.experienceLevel == 0, "souls affected XP");
        var registry = test.getLevel().registryAccess();
        var copy = ItemStack.parse(registry, stack.save(registry)).orElseThrow();
        test.assertTrue(ItemStack.matches(stack, copy), "equipment round trip failed");
        test.succeed();
    }
}
