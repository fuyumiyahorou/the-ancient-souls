package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.*;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.travel.Travel;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

final class AfterInstall {
    private static final String TRACKED = "tas_save_check:sample";
    private static final String POST = "tas_save_check:after";

    private static Vec3 home;
    private static boolean returned;
    private static CompletableFuture<Boolean> pending;
    private static int waited;
    private static ChunkPos spawn;
    private static int spawnTicketDistance;
    private static final Set<ChunkPos> unloaded = new HashSet<>();
    private static Consumer<ChunkEvent.Unload> witness;

    // The audit starts after a clean restart. Leave the actual four house chunks, then
    // wait for both the terrain and the entity sections to be evicted before returning.
    static boolean reload(Minecraft mc) {
        if (pending != null) {
            if (!pending.isDone()) return false;
            if (pending.join()) return true;
        }
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> {
            expect(WORLD_LABEL.equals(server.getWorldData().getLevelName()), "foreign save");
            var p = server.getPlayerList().getPlayer(id);
            expect(p != null && p.isAlive(), "missing traveller");
            var world = p.serverLevel();
            var source = world.getChunkSource();
            if (home == null) {
                expect(p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                        && p.blockPosition().closerThan(BASE, 5) && PlayerState.permanent(p).getBoolean(POST)
                        && PlayerState.souls(p) == 62, "wrong audit starting state");
                checkLegacy(p, "before_unload", false);
                home = p.position();
                var away = world.getSharedSpawnPos();
                if (away.closerThan(BASE, 256)) away = BASE.east(384);
                witness = event -> {
                    if (event.getLevel() == world && LegacySnapshot.CHUNKS.contains(event.getChunk().getPos()))
                        unloaded.add(event.getChunk().getPos());
                };
                NeoForge.EVENT_BUS.addListener(ChunkEvent.Unload.class, witness);
                p.setGameMode(GameType.SPECTATOR);
                p.teleportTo(world, away.getX() + .5, away.getY() + 8, away.getZ() + .5, 0, 0);
                // The fixture is directly above spawn on seed 77113. Match ServerLevel.setDefaultSpawnPos
                // without changing the saved spawn point, game rules, or any forced-chunk records.
                spawn = new ChunkPos(world.getSharedSpawnPos());
                spawnTicketDistance = world.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS) + 1;
                if (spawnTicketDistance > 1) {
                    source.removeRegionTicket(TicketType.START, spawn, spawnTicketDistance, Unit.INSTANCE);
                    System.out.println("TAS_CHECK_OLD_SPAWN suspended=" + spawn + " distance=" + spawnTicketDistance);
                }
            } else if (!returned) {
                boolean absent = unloaded.containsAll(LegacySnapshot.CHUNKS);
                for (var pos : LegacySnapshot.CHUNKS)
                    if (source.getChunkNow(pos.x, pos.z) != null || world.areEntitiesLoaded(pos.toLong())) absent = false;
                if (!absent && ++waited < 700) return false;
                if (spawnTicketDistance > 1) {
                    source.addRegionTicket(TicketType.START, spawn, spawnTicketDistance, Unit.INSTANCE);
                    System.out.println("TAS_CHECK_OLD_SPAWN restored=" + spawn + " distance=" + spawnTicketDistance);
                }
                NeoForge.EVENT_BUS.unregister(witness);
                witness = null;
                p.teleportTo(world, home.x, home.y, home.z, 0, 0);
                if (!absent) p.setGameMode(GameType.SURVIVAL);
                expect(absent, "old chunks did not unload observed=" + unloaded);
                System.out.println("TAS_CHECK_OLD_UNLOAD_OK events=" + unloaded + " entitySections=absent");
                returned = true;
                waited = 0;
            } else {
                boolean ready = true;
                for (var pos : LegacySnapshot.CHUNKS)
                    if (source.getChunkNow(pos.x, pos.z) == null || !world.areEntitiesLoaded(pos.toLong())
                            || !world.isPositionEntityTicking(pos.getMiddleBlockPosition(BASE.getY()))) ready = false;
                if (!ready && ++waited < 700) return false;
                p.setGameMode(GameType.SURVIVAL);
                expect(ready, "old chunks did not reload");
                return true;
            }
            return false;
        });
        return false;
    }

    private static void checkLegacy(ServerPlayer p, String stage, boolean first) {
        var world = p.serverLevel();
        for (var pos : BlockPos.betweenClosed(BASE.offset(-5,-1,-5), BASE.offset(5,4,5))) {
            int dy = pos.getY() - BASE.getY();
            boolean side = Math.abs(pos.getX() - BASE.getX()) == 5 || Math.abs(pos.getZ() - BASE.getZ()) == 5;
            var expected = dy == -1 || dy == 4 ? Blocks.STONE_BRICKS : side ? Blocks.GLASS
                    : pos.equals(BASE.west(2)) ? Blocks.CHEST
                    : !first && pos.equals(BASE.north(2)) ? Travel.WAYSTONE.get() : Blocks.AIR;
            expect(world.getBlockState(pos).is(expected), "legacy house changed at " + pos);
        }
        var old = (ChestBlockEntity)world.getBlockEntity(BASE.west(2));
        expect(old != null && old.getContainerSize() == 27, "lost legacy chest");
        for (int i = 0; i < old.getContainerSize(); i++) {
            var expected = switch (i) {
                case 0 -> sword(p);
                case 6 -> new ItemStack(Items.ELYTRA);
                case 19 -> new ItemStack(Items.COPPER_INGOT, 43);
                default -> ItemStack.EMPTY;
            };
            expect(ItemStack.matches(old.getItem(i), expected), "legacy chest changed slot " + i);
        }
        expect(GearPolicy.disabled(old.getItem(0)) && !GearPolicy.disabled(old.getItem(6))
                && old.getItem(6).canElytraFly(p) && p.inventoryMenu.getSlot(6).mayPlace(old.getItem(6)), "legacy rules");
        var area = new AABB(BASE).inflate(5);
        var mobs = world.getEntitiesOfClass(Skeleton.class, area);
        expect(mobs.size() == 1, "old skeleton disappeared");
        var skeleton = mobs.getFirst();
        var goals = skeleton.goalSelector.getAvailableGoals();
        expect(ItemStack.matches(skeleton.getMainHandItem(), new ItemStack(Items.BOW))
                && goals.stream().anyMatch(g -> g.getGoal() instanceof net.minecraft.world.entity.ai.goal.MeleeAttackGoal)
                && goals.stream().noneMatch(g -> g.getGoal() instanceof net.minecraft.world.entity.ai.goal.RangedBowAttackGoal<?>),
                "legacy skeleton gear or AI changed");
        if (first) {
            var held = p.getMainHandItem();
            var sharp = world.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            expect(p.getInventory().selected == 0 && ItemStack.matches(held, sword(p))
                    && held.getTagEnchantments().getLevel(sharp) == 3 && held.getDamageValue() == 83
                    && held.getEnchantmentLevel(sharp) == 0 && held.getAttributeModifiers().modifiers().isEmpty()
                    && NeoForge.EVENT_BUS.post(new AttackEntityEvent(p, skeleton)).isCanceled(), "legacy sword effective or rewritten");
            System.out.println("TAS_CHECK_OLD_SWORD_OK held=River_Iron damage=83 storedSharpness=3 activeSharpness=0 modifiers=0 attack=blocked");
        }
        skeleton.performRangedAttack(p, 1);
        expect(world.getEntitiesOfClass(AbstractArrow.class, area, arrow -> arrow.getOwner() == skeleton).isEmpty(), "old bow fired");
        var villagers = world.getEntitiesOfClass(Villager.class, area);
        expect(villagers.size() == 1, "old trader lost or duplicated");
        var trader = villagers.getFirst();
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(p, InteractionHand.MAIN_HAND, trader));
        var offers = trader.getOffers();
        expect(offers.size() == 1, "legacy offer lost or duplicated");
        var offer = offers.getFirst();
        var result = offer.assemble();
        expect(Equipment.isHead(result) && ItemStack.matches(offer.getResult(), result)
                && ItemStack.matches(offer.getBaseCostA(), new ItemStack(Items.EMERALD, 7)), "legacy trade");
        var ops = world.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
        var savedOffer = net.minecraft.world.item.trading.MerchantOffer.CODEC.encodeStart(ops, offers.getFirst()).getOrThrow();
        expect(savedOffer instanceof CompoundTag offerTag && ItemStack.matches(sword(p),
                ItemStack.parseOptional(world.registryAccess(), offerTag.getCompound("sell"))), "saved trade output overwritten");
        expect(world.getRecipeManager().byKey(ResourceLocation.withDefaultNamespace("iron_sword")).isEmpty(), "legacy pack order");
        LegacySnapshot.verify(world, old, skeleton, trader, stage);
        System.out.println("TAS_CHECK_OLD_WORLD_OK stage=" + stage + " blocks=726 chest=" + old.getBlockPos()
                + " slots=27 elytra=usable skeleton=" + skeleton.getUUID() + " bow=blocked/melee trader=" + trader.getUUID()
                + " offers=1 emeralds=7 uses=" + offer.getUses() + "/" + offer.getMaxUses()
                + " saved=River_Iron previewAndOutput=" + result);
    }

    static void execute(ServerPlayer p, String mode, int step) {
        var world = p.serverLevel();
        checkLegacy(p, mode + "_" + step, mode.equals("adopt") && step == 0);
        var area = new AABB(BASE).inflate(5);
        var progress = PlayerState.permanent(p);
        var inv = p.getInventory();
        if (mode.equals("adopt") && step == 0) {
            expect(!progress.contains(TRACKED), "use a new seed before adopting");
            var parts = Equipment.parts(Equipment.create("sword","ember_steel"));
            var sharp = world.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            parts.getFirst().enchant(sharp, 2);
            parts.get(1).enchant(sharp, 2);
            var weapon = Equipment.assemble(parts.getFirst(), parts.get(1), parts.get(2));
            weapon.hurtAndBreak(19, p, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
            expect(weapon.getEnchantments().getLevel(sharp) == 3, "assembly");
            progress.put(TRACKED, weapon.save(world.registryAccess()));
            inv.selected = 4;
            inv.setItem(4, weapon);
            inv.setItem(40, new ItemStack(Items.GOLD_INGOT, 17));
            PlayerState.setSouls(p, 55);
            PlayerState.setSkill(p, "attack", 11);
            PlayerState.setPerk(p, "defense", 3);
            var waystone = BASE.north(2);
            world.setBlockAndUpdate(waystone, Travel.WAYSTONE.get().defaultBlockState());
            Travel.interact(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, waystone,
                new BlockHitResult(waystone.getCenter(), Direction.UP, waystone, false)));
            p.closeContainer();
            System.out.println("TAS_CHECK_LEGACY_OK saved=" + p.getUUID());
            HarvestCheck.adopt(p);
            p.kill();
            return;
        }
        expect(PlayerState.skill(p,"attack") == 11 && PlayerState.perk(p,"defense") == 3, "skill rollback");
        expect(world.getBlockState(BASE.north(2)).is(Travel.WAYSTONE.get()), "lost waystone");
        expect(progress.getCompound("waystones").getCompound("minecraft:overworld")
            .contains(Long.toString(BASE.north(2).asLong())), "lost activated waystone");
        var marks = world.getEntitiesOfClass(ArmorStand.class,area, a -> a.getTags().contains("the_ancient_souls:remains"));
        if (mode.equals("adopt")) {
            expect(PlayerState.souls(p) == 0 && inv.isEmpty() && marks.size() == 1, "respawn mismatch");
            inv.setItem(8, new ItemStack(Items.BREAD, 6));
            PlayerState.addSouls(p, 7);
            if ("0.3.2".equals(System.getProperty("tas.expectedRelease"))) {
                // Pre-six-part save with a severe leg wound after the foot damage is folded in.
                progress.putBoolean("checkFootMigration", true);
                PlayerState.vitals(p).putFloat("hp_left_leg",4);
                PlayerState.vitals(p).putFloat("hp_left_foot",2);
                PlayerState.vitals(p).putInt("treat_target",6);
            }
            System.out.println("TAS_CHECK_RESPAWN_OK one marker; 7 souls and 6 loaves after respawn");
            return;
        }
        if (progress.getBoolean("checkFootMigration")) {
            var body = PlayerState.vitals(p);
            expect(!body.contains("hp_left_foot") && body.getFloat("hp_left_leg")==2
                    && body.getInt("treat_target")==4,"foot migration "+body);
            System.out.println("TAS_CHECK_MIGRATE_OK six parts, leg 2/8, bandage target 4");
        }
        if (mode.equals("recover")) {
            expect(marks.size()==1 && inv.getItem(8).getCount()==6 && PlayerState.souls(p)==7, "first reload failed");
            HarvestCheck.recover(p);
            var marker = marks.getFirst();
            p.teleportTo(marker.getX()+1.1, marker.getY(), marker.getZ());
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
            progress.putBoolean(POST, true);
        }
        expect(progress.getBoolean(POST) && PlayerState.souls(p) == 62, "duplicate or lost soul credit");
        var expected = ItemStack.parse(world.registryAccess(), progress.getCompound(TRACKED)).orElseThrow();
        expect(ItemStack.matches(inv.getItem(0), sword(p)) && inv.selected == 4 && ItemStack.matches(expected,p.getMainHandItem())
            && p.getOffhandItem().is(Items.GOLD_INGOT) && p.getOffhandItem().getCount()==17, "equipment or slot mismatch");
        if (mode.equals("audit")) {
            expect(returned && marks.size()==1 && inv.countItem(Items.BREAD)==0, "spare inventory is missing");
            var marker = marks.getFirst();
            p.setShiftKeyDown(true);
            try {
                NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
                expect(marker.isRemoved(), "marker survived final collection");
                NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
            } finally {
                p.setShiftKeyDown(false);
            }
            expect(PlayerState.souls(p)==62 && inv.countItem(Items.BREAD)==6
                    && inv.countItem(Items.IRON_SWORD)==1 && inv.countItem(expected.getItem())==1
                    && inv.countItem(Items.GOLD_INGOT)==17, "replayed or lost rewards");
            System.out.println("TAS_CHECK_OLD_RELOAD_OK chunks=" + LegacySnapshot.CHUNKS.size()
                    + " staleRetry=ignored marker=removed souls=62 bread=6 legacySword=1 assembledSword=1 gold=17");
            HarvestCheck.audit(p);
            SleepCheck.begin(p);
        }
        System.out.println("TAS_CHECK_PERSIST_OK " + mode + " 62 souls; slot 4 and offhand; original gear NBT");
    }
}
