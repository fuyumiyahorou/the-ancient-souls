package dev.theancientsouls.golden.trade;

import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.world.CalendarQuota;
import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Persistent counters only. Prices and goods are rebuilt from a closed catalogue, never read from NBT. */
public final class PiglinMarket {
    private static final CalendarQuota QUOTA=new CalendarQuota("Day","Last");
    private final Piglin pig;
    private final ArrayList<String> keys=new ArrayList<>();
    private MerchantOffers offers;
    private Player buyer;
    private Object rules;
    private int stage, tribe;
    private boolean sold;

    public PiglinMarket(Piglin pig) { this.pig=pig; }
    private CompoundTag data() { return PiglinTrade.data(pig); }
    private int stage() { return pig.level() instanceof ServerLevel level?WorldPressure.stage(level):0; }

    void begin(ServerPlayer player) {
        buyer=player;
        rebuild();
        ServerLevel world=player.server.overworld();
        restock(world.getDayTime(),world.getGameTime());
    }

    void customer(Player player) { buyer=player; }

    Player customer() {
        if (buyer==null || !PiglinTrade.canTrade(pig,buyer) || rules!=Workshop.current()
                || tribe!=PiglinTrade.tribe(pig) || stage!=stage()) return null;
        return buyer;
    }

    boolean busy() {
        return buyer instanceof ServerPlayer p && !p.hasDisconnected() && p.containerMenu instanceof MerchantMenu menu
                && menu.getOffers()==offers;
    }

    int xp() { return Math.clamp(data().getInt("Xp"),0,250); }

    int rank() {
        int rank=1;
        while (rank<5 && xp()>=VillagerData.getMaxXpPerLevel(rank)) rank++;
        return rank;
    }

    void clientOffers(MerchantOffers offers) { this.offers=offers; }

    MerchantOffers offers() {
        if (offers==null) rebuild();
        return offers;
    }

    private void add(String key,int price,ItemStack stack,int limit,int experience) {
        int uses=Math.clamp(data().getCompound("Used").getInt(key),0,limit);
        offers.add(new MerchantOffer(new ItemCost(Items.GOLD_INGOT,price),Optional.empty(),stack,
                uses,limit,experience,0f));
        keys.add(key);
    }

    private void rebuild() {
        stage=stage();
        tribe=PiglinTrade.tribe(pig);
        rules=Workshop.current();
        keys.clear();
        offers=new MerchantOffers();
        add("gravel",1,new ItemStack(Items.GRAVEL,12),12,2);
        add("string",1,new ItemStack(Items.STRING,6),12,2);
        add("quartz",2,new ItemStack(Items.QUARTZ,8),10,3);
        add("blackstone",1,new ItemStack(Items.BLACKSTONE,12),12,2);
        add("leather",2,new ItemStack(Items.LEATHER,4),8,3);
        int rank=rank();
        if (rank<2) return;
        add("obsidian",2,new ItemStack(Items.OBSIDIAN,2),8,5);
        add("fire",1,new ItemStack(Items.FIRE_CHARGE,2),8,5);
        add("sand",1,new ItemStack(Items.SOUL_SAND,8),10,5);
        add("arrow",2,new ItemStack(Items.SPECTRAL_ARROW,8),10,5);
        add("water",1,PotionContents.createItemStack(Items.POTION,Potions.WATER),8,5);
        if (rank<3) return;
        add("pearl",5,new ItemStack(Items.ENDER_PEARL,2),6,10);
        add("crying",4,new ItemStack(Items.CRYING_OBSIDIAN,2),6,10);
        add("resist",6,PotionContents.createItemStack(Items.POTION,Potions.FIRE_RESISTANCE),4,10);
        add("splash",8,PotionContents.createItemStack(Items.SPLASH_POTION,Potions.FIRE_RESISTANCE),4,10);
        if (stage>=2) {
            var alloy=switch (tribe) {
                case 1 -> Materials.RED_GOLD_INGOT;
                case 2 -> Materials.VIOLET_GOLD_INGOT;
                case 3 -> Materials.WHITE_GOLD_INGOT;
                case 4 -> Materials.DARK_GOLD_INGOT;
                default -> Materials.STEEL_INGOT;
            };
            add("alloy",12,alloy.toStack(),3,12);
        }
        if (rank<4) return;
        add("iron",2,new ItemStack(Items.IRON_NUGGET,18),8,15);
        book("minecraft:soul_speed",RuneTiers.STANDARD,18);
        if (stage<3) return;
        String part=switch (tribe) {
            case 1 -> "red_gold_axe_head";
            case 2 -> "violet_gold_dagger_blade";
            case 3 -> "white_gold_spear_head";
            case 4 -> "dark_gold_pickaxe_head";
            default -> "steel_sword_blade";
        };
        var head=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,part)).getDefaultInstance();
        if (Equipment.isHead(head) && !head.isEnchanted()) add("part",32,head,2,20);
        if (rank==5) book(MOD_ID+":advanced_efficiency",RuneTiers.ADVANCED,48);
    }

    private void book(String id,String tier,int price) {
        pig.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(ResourceLocation.parse(id))
                .filter(e->tier.equals(RuneTiers.tier(e)))
                .ifPresent(e->add(id,price,EnchantedBookItem.createForEnchantment(new EnchantmentInstance(e,1)),2,20));
    }

    void purchase(MerchantOffer offer) {
        if (pig.level().isClientSide || buyer==null || offers==null || offer.isOutOfStock()) return;
        int index=offers.indexOf(offer);
        if (index<0) return;
        pig.setPersistenceRequired();
        offer.increaseUses();
        var tag=data();
        var used=tag.getCompound("Used");
        used.putInt(keys.get(index),offer.getUses());
        tag.put("Used",used);
        tag.putInt("Xp",Math.min(250,xp()+offer.getXp()));
        dev.theancientsouls.realms.RealmRunes.observe(buyer,offer.getResult());
        sold=true;
    }

    // MerchantResultSlot calls this after payment, including for failed takes. Never credit a second time.
    void applyXp(int ignored) {
        if (!sold) return;
        sold=false;
        rebuild();
        sync();
    }

    private void sync() {
        if (buyer instanceof ServerPlayer player && player.containerMenu instanceof MerchantMenu menu
                && menu.getOffers()==offers) {
            menu.slotsChanged(menu.getSlot(0).container);
            player.sendMerchantOffers(menu.containerId,offers,rank(),xp(),true,true);
        }
    }

    boolean restock(long dayTime,long now) {
        long day=Math.floorDiv(dayTime,24000);
        int time=Math.floorMod(dayTime,24000);
        var tag=data();
        if (time<2000 || time>=9000 || tag.getCompound("Used").isEmpty()) return false;
        boolean same=QUOTA.sameDay(tag,day);
        if (!same && !QUOTA.available(tag,day,now)) return false;
        int count=same?tag.getInt("Restocks"):0;
        if (count>=2 || count>0 && now-tag.getLong("Last")<=2400) return false;
        QUOTA.record(tag,day,now);
        tag.putInt("Restocks",count+1);
        tag.remove("Used");
        if (offers!=null) offers.forEach(MerchantOffer::resetUses);
        sync();
        return true;
    }

    void tick(ServerLevel level) {
        if (buyer!=null) {
            if (!busy()) buyer=null;
            else if (customer()==null) buyer.closeContainer();
            else {
                pig.getNavigation().stop();
                pig.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            }
        }
        if ((pig.tickCount+pig.getId())%20==0 && PiglinTrade.role(pig).sells()) {
            var world=level.getServer().overworld();
            restock(world.getDayTime(),world.getGameTime());
        }
    }
}
