package dev.theancientsouls.golden.trade;

import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.expedition.BossIdentities;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Roles belong to individual piglins, never to a position, armour set or current biome. */
public final class PiglinTrade {
    static final String DATA=MOD_ID+":gold_trade";
    private static final String ROLE=MOD_ID+":gold_role", TRIBE=MOD_ID+":gold_tribe";
    private PiglinTrade() {}

    public enum Role {
        ORDINARY,SOLDIER,PATROL,ESCORT,TRADER,CARAVAN,COURT,ELITE,ROYAL;
        public boolean sells() { return this==ORDINARY || merchant(); }
        public boolean merchant() { return this==TRADER || this==CARAVAN || this==COURT; }
        public boolean ignoresGold() { return this==ELITE || this==ROYAL; }
    }

    public static void register(IEventBus bus) {
        bus.addListener((FMLCommonSetupEvent e)->e.enqueueWork(()->{
            NeoForge.EVENT_BUS.register(Skirmishes.class);
        }));
    }

    public static void assign(Piglin pig,Role role,int tribe) {
        if (tribe<0 || tribe>4 || role==null) throw new IllegalArgumentException("Invalid piglin office");
        var tag=pig.getPersistentData();
        tag.putString(ROLE,role.name());
        tag.putInt(TRIBE,tribe);
    }

    public static Role role(Piglin pig) {
        String raw=pig.getPersistentData().getString(ROLE);
        if (raw.isEmpty()) return Role.ORDINARY;
        try { return Role.valueOf(raw); }
        catch (IllegalArgumentException invalid) { return Role.SOLDIER; }
    }

    public static int tribe(Piglin pig) {
        return Math.clamp(pig.getPersistentData().getInt(TRIBE),0,4);
    }

    static boolean leader(Mob mob) {
        return GuardianIdentity.isGuardian(mob) || BossIdentities.of(mob)!=null || mob.getTags().contains(MOD_ID+":boss");
    }

    public static boolean combatant(LivingEntity entity) {
        if (!(entity instanceof Mob mob) || !mob.isAlive() || mob.isBaby() || leader(mob)) return false;
        if (mob instanceof Piglin pig) return !role(pig).merchant() && ((PiglinMerchant)pig).getTradingPlayer()==null;
        return Skirmishes.gold(mob) || Skirmishes.legion(mob);
    }

    public static boolean currency(ItemStack stack) {
        return stack.is(Items.GOLD_INGOT) || stack.isPiglinCurrency();
    }

    /** Transfer ownership exactly once even for a piglin loaded halfway through admiring a legacy ingot. */
    public static boolean refund(Piglin pig) {
        ItemStack held=pig.getOffhandItem();
        if (!currency(held)) return false;
        if (!pig.level().isClientSide) {
            pig.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,ItemStack.EMPTY);
            var item=new net.minecraft.world.entity.item.ItemEntity(pig.level(),pig.getX(),pig.getY()+.5,pig.getZ(),held);
            item.setDefaultPickUpDelay();
            if (!pig.level().addFreshEntity(item)) pig.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,held);
        }
        return true;
    }

    public static boolean canTrade(Piglin pig,Player player) {
        return player!=null && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isSleeping() && !(player instanceof FakePlayer) && player.level()==pig.level()
                && pig.isAlive() && !pig.isRemoved() && pig.isAdult() && !leader(pig) && role(pig).sells()
                && player.distanceToSqr(pig)<=36 && pig.getTarget()==null
                && !pig.getBrain().hasMemoryValue(MemoryModuleType.ANGRY_AT)
                && !pig.getBrain().hasMemoryValue(MemoryModuleType.UNIVERSAL_ANGER)
                && (player.isCreative() || PiglinAi.isWearingGold(player));
    }

    public static InteractionResult visit(Piglin pig,Player player) {
        if (!pig.isAdult() || player.isSecondaryUseActive() || player.isSpectator()) return InteractionResult.PASS;
        if (pig.level().isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer buyer) || buyer.containerMenu!=buyer.inventoryMenu
                || !buyer.inventoryMenu.getCarried().isEmpty() || !canTrade(pig,player)) return InteractionResult.PASS;
        var merchant=(PiglinMerchant)pig;
        var market=merchant.ancient$market(true);
        if (market.busy()) return InteractionResult.FAIL;
        market.begin(buyer);
        pig.getNavigation().stop();
        merchant.openTradingScreen(buyer,Component.translatable("trade."+MOD_ID+".stall",pig.getDisplayName()),market.rank());
        if (!(buyer.containerMenu instanceof MerchantMenu menu) || menu.getOffers()!=market.offers()) {
            merchant.setTradingPlayer(null);
            return InteractionResult.FAIL;
        }
        return InteractionResult.CONSUME;
    }

    static CompoundTag data(Piglin pig) {
        var root=pig.getPersistentData();
        if (!root.contains(DATA,net.minecraft.nbt.Tag.TAG_COMPOUND)) root.put(DATA,new CompoundTag());
        return root.getCompound(DATA);
    }
}
