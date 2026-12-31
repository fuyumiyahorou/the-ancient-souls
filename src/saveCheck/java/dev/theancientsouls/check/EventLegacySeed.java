package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.DelveProgress;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.realms.RealmStructure;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Only 0.40 APIs here. No direct edits to graves, realm progress, food or unlock ledgers. */
final class EventLegacySeed {
    static final String KEY="tas_save_check:event_legacy";
    private static final String REALM="tas_save_check:realms_";
    private static final List<String> RUNES=List.of("minecraft:sharpness","the_ancient_souls:advanced_sharpness",
            "the_ancient_souls:pinnacle_sharpness");
    private static final int[] SLOTS={11,12,13,36,37,38,39};
    private static int step,wait;
    private static CompletableFuture<Void> work;

    static boolean tick(Minecraft mc) {
        if (step==0) {
            if (ProgressionSeed.tick(mc)) step++;
            return false;
        }
        if (step==1) {
            if (RealmCheck.tick(mc,false)) step++;
            return false;
        }
        if (work!=null) {
            if (!work.isDone()) return false;
            work.join();
            work=null;
        }
        if (mc.screen!=null) return false;
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        expect(++wait<220,"legacy setup step "+step);
        switch (step) {
            case 2 -> work=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
            case 3 -> {
                if (!mc.player.getMainHandItem().is(Items.APPLE) || mc.player.getFoodData().getFoodLevel()>=20) return false;
                mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);
                mc.options.keyUse.setDown(true);
            }
            case 4 -> {
                if (!mc.player.getMainHandItem().is(Items.APPLE)) mc.options.keyUse.setDown(false);
                if (Potential.foodCount(mc.player)!=1 || mc.player.isUsingItem()) return false;
                mc.options.keyUse.setDown(false);
                work=server.submit(()->capture(server.getPlayerList().getPlayer(id)));
            }
            case 5 -> { return true; }
        }
        step++;
        wait=0;
        return false;
    }

    private static void prepare(ServerPlayer p) {
        expect(origin().equals(System.getProperty("tas.expectedRelease")) && p.isAlive(),"wrong seed build");
        var inv=p.getInventory();
        p.setItemSlot(EquipmentSlot.CHEST,inv.removeItemNoUpdate(9));
        p.setItemSlot(EquipmentSlot.LEGS,inv.removeItemNoUpdate(10));
        Trauma.reconcile(p);
        var registry=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (int i=1;i<=2;i++) {
            var key=registry.getHolder(ResourceLocation.parse(RUNES.get(i))).orElseThrow();
            var weapon=Equipment.create("sword","iron");
            var parts=Equipment.parts(weapon);
            var blade=parts.getFirst();
            blade.enchant(key,3);
            expect(EnchantmentGrid.save(blade,Map.of(key,39)),"legacy shape "+i);
            inv.setItem(11+i,Equipment.withParts(weapon,parts));
            if (i==2) {
                var contents=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                contents.set(key,1);
                var book=new ItemStack(Items.ENCHANTED_BOOK);
                book.set(DataComponents.STORED_ENCHANTMENTS,contents.toImmutable());
                inv.setItem(16,book);
                RealmRunes.observe(p,book);
                inv.removeItemNoUpdate(16);
            }
        }
        PlayerState.setPerk(p,"potential",1);
        inv.setItem(15,Potential.CRYSTAL.toStack());
        expect(AllocationRequest.capture(p,0,15).handle(p),"legacy allocation failed");
        // The stand may have materialized at the center of the respawn platform.
        // Eat facing outwards so a held use key cannot reclaim the grave.
        var base=BlockPos.of(p.getPersistentData().getCompound(ProgressionSeed.KEY).getLong("base"));
        int side=grave(p).contains("Position") && BlockPos.of(grave(p).getLong("Position")).getX()>base.getX() ? -1 : 1;
        p.teleportTo(p.serverLevel(),base.getX()+.5+side*4,base.getY(),base.getZ()+.5,-90*side,-30);
        p.getFoodData().setFoodLevel(4);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.APPLE));
        p.inventoryMenu.broadcastFullState();
    }

    private static CompoundTag grave(ServerPlayer p) {
        var graves=p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList("the_ancient_souls:remains",Tag.TAG_COMPOUND);
        expect(graves.size()==1 && graves.getCompound(0).getInt("Souls")==137,"legacy grave");
        return graves.getCompound(0);
    }

    private static void capture(ServerPlayer p) {
        var record=new CompoundTag();
        record.putString("origin",System.getProperty("tas.expectedRelease"));
        record.put("grave",grave(p).copy());
        var permanent=PlayerState.permanent(p);
        for (String key:List.of("potential","pinnacle_books","pinnacle_revision","realm_runes","skill_defense",
                "skill_enchanting","perk_potential")) record.put(key,permanent.get(key).copy());
        for (int slot:SLOTS) record.put("slot"+slot,p.getInventory().getItem(slot).save(p.registryAccess()));
        p.getPersistentData().put(KEY,record);
        verify(p);
    }

    static String origin() {
        if ("maplegacy".equals(System.getProperty("tas.saveCheck"))) return "0.43.0";
        return "alignment".equals(System.getProperty("tas.saveCheck")) ? "0.41.0" : "0.40.0";
    }

    static void verify(ServerPlayer p) {
        var data=p.getPersistentData();
        var record=data.getCompound(KEY);
        expect(origin().equals(record.getString("origin")) && grave(p).equals(record.getCompound("grave")),"grave or origin changed");
        var permanent=PlayerState.permanent(p);
        for (String key:List.of("potential","pinnacle_books","pinnacle_revision","realm_runes","skill_defense",
                "skill_enchanting","perk_potential")) expect(record.get(key).equals(permanent.get(key)),"ledger changed "+key);
        expect(Potential.permanent(p,0)==1 && Potential.foodCount(p)==1 && Potential.stage(p)==1
                && permanent.getCompound("potential").getCompound("foods").getBoolean("minecraft:apple")
                && RealmRunes.learned(p)==7,"missing legacy progression");
        var inv=p.getInventory();
        for (int slot:SLOTS) {
            var expected=ItemStack.parseOptional(p.registryAccess(),record.getCompound("slot"+slot));
            expect(!expected.isEmpty() && ItemStack.matches(expected,inv.getItem(slot)),"changed components "+slot);
        }
        expect(ArmorSets.inspect(p).count("iron")==4 && ArmorSets.piece(inv.getItem(36)).heavy()
                && ArmorSets.piece(inv.getItem(38)).heavy() && !ArmorSets.piece(inv.getItem(37)).heavy()
                && !ArmorSets.piece(inv.getItem(39)).heavy() && Trauma.max(p,0)==11,"mixed armor");
        var registry=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (int i=0;i<3;i++) {
            var blade=Equipment.parts(inv.getItem(11+i)).getFirst();
            var key=registry.getHolder(ResourceLocation.parse(RUNES.get(i))).orElseThrow();
            expect(blade.getTagEnchantments().getLevel(key)==3 && (i!=2 || RealmRunes.knows(p,key))
                    && Map.of(key,39).equals(EnchantmentGrid.layout(blade,blade.getTagEnchantments())),"rune "+i);
        }
        int kind=0;
        for (var dimension:List.of(Level.OVERWORLD,Level.NETHER,Level.END)) {
            var level=p.serverLevel().getServer().getLevel(dimension);
            String key=REALM+(2*kind+1);
            kind++;
            var entry=BlockPos.of(data.getLong(key+"entry"));
            level.getChunkAt(entry);
            var site=RealmStructure.find(level,entry);
            expect(site!=null && site.kind()==kind && site.seed()==data.getLong(key+"seed")
                    && site.center().asLong()==data.getLong(key+"center") && site.entrance().equals(entry)
                    && DelveProgress.get(level).mask(site)==7,"realm progress "+kind);
        }
        System.out.println("TAS_EVENT_LEGACY origin="+origin()+" build="+System.getProperty("tas.expectedRelease")
                +" mixed=2+2 permanentHead=1 foods=apple runes=3xIII mask=39 learned=7+pinnacle_sharpness"
                +" realms=7/7/7 graveSouls=137 components=7");
    }
}
