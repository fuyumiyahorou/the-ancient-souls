package dev.theancientsouls.illager.rewards;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.BossRewards;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.illager.king.WarKing;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class IllagerRewards {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> INGOT=ITEMS.registerSimpleItem("regal_ingot",new Item.Properties().fireResistant());
    public static final ResourceKey<Enchantment> COVENANT=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"covenant_fangs"));
    private static final ResourceLocation HEAD=ResourceLocation.fromNamespaceAndPath(MOD_ID,"regal_axe_head");
    private static final ResourceLocation AXE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"modular_axe");
    private static final String MARK=MOD_ID+":regal_fang", READY=MOD_ID+":fang_ready";
    private IllagerRewards() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) event.accept(INGOT.get());
        });
        BossRewards.register(WarKing.ID,IllagerRewards::reward);
        for (var unit:IllagerArmy.Unit.values()) if (unit.officer())
            BossRewards.register(unit.encounterId(),IllagerArmy::reward);
    }

    private static void reward(Mob mob,int stage) {
        if (!(mob instanceof WarKing king) || !(king.level() instanceof ServerLevel level)) return;
        king.spawnAtLocation(new ItemStack(INGOT.get(),7+king.getRandom().nextInt(3)));
        if (king.getRandom().nextInt(100)<35) level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(COVENANT).ifPresent(key->king.spawnAtLocation(
                        EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    static boolean regal(ItemStack stack) {
        if (!AXE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())) || Equipment.broken(stack)) return false;
        var parts=Equipment.parts(stack);
        return parts.size()==3 && HEAD.equals(BuiltInRegistries.ITEM.getKey(parts.getFirst().getItem()))
                && !Equipment.inactive(parts.getFirst());
    }

    private static boolean marked(EvokerFangs fangs) {
        return fangs.getPersistentData().contains(MARK);
    }

    private static boolean hostile(ServerPlayer owner,LivingEntity target) {
        return target instanceof Enemy && !owner.isAlliedTo(target) && !target.isAlliedTo(owner);
    }

    /** Only Combat's accepted primary hit can cast. The actual striking hand supplies both effects. */
    public static void strike(ServerPlayer player,LivingEntity target,ItemStack weapon,boolean heavy) {
        if (!player.isAlive() || player.isSpectator() || target.level()!=player.level()
                || !hostile(player,target) || Equipment.broken(weapon)) return;
        var level=player.serverLevel();
        boolean artifact=heavy && regal(weapon);
        long now=level.getGameTime();
        var data=dev.theancientsouls.core.PlayerState.permanent(player);
        boolean rune=(!data.contains(READY) || data.getLong(READY)<=now)
                && level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(COVENANT)
                        .filter(key->weapon.getEnchantmentLevel(key)>0).isPresent();
        if (!artifact && !rune) return;
        var delta=target.position().subtract(player.position()).multiply(1,0,1);
        if (delta.lengthSqr()<.001 || delta.lengthSqr()>64) return;
        var axis=delta.normalize();
        float yaw=(float)Math.atan2(axis.z,axis.x);
        int length=artifact ? (rune?5:3) : 1;
        for (int i=0;i<length;i++) {
            Vec3 point=target.position().add(axis.scale(i*1.2));
            var feet=BlockPos.containing(point);
            if (level.getChunkSource().getChunkNow(feet.getX()>>4,feet.getZ()>>4)==null
                    || !level.getWorldBorder().isWithinBounds(feet) || !level.getFluidState(feet).isEmpty()
                    || !level.getBlockState(feet).getCollisionShape(level,feet).isEmpty()
                    || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)
                    || level.clip(new ClipContext(player.getEyePosition(),point.add(0,.35,0),
                            ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType()!=HitResult.Type.MISS) break;
            var fang=new EvokerFangs(level,point.x,feet.getY(),point.z,yaw,4+i*2,player);
            fang.getPersistentData().putLong(MARK,now);
            if (!level.addFreshEntity(fang)) break;
            if (i==0 && rune) data.putLong(READY,now+60);
        }
    }

    @SubscribeEvent public static void expire(EntityTickEvent.Pre e) {
        if (!(e.getEntity() instanceof EvokerFangs fang) || !(fang.level() instanceof ServerLevel level) || !marked(fang)) return;
        long age=level.getGameTime()-fang.getPersistentData().getLong(MARK);
        if (age<0 || age>40 || !(fang.getOwner() instanceof ServerPlayer p)
                || p.level()!=level || !p.isAlive() || p.isRemoved() || p.isSpectator()) {
            e.setCanceled(true);
            fang.discard();
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void protect(LivingIncomingDamageEvent e) {
        if (!(e.getSource().getDirectEntity() instanceof EvokerFangs fang) || !marked(fang)) return;
        if (!(fang.getOwner() instanceof ServerPlayer p) || p.level()!=fang.level() || !p.isAlive()
                || !hostile(p,e.getEntity()) || !p.hasLineOfSight(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (HEAD.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())) || regal(stack))
            event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".regal_axe"));
        if (stack.getTagEnchantments().keySet().stream().anyMatch(key->key.is(COVENANT))
                || stack.getOrDefault(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                        net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY).keySet().stream().anyMatch(key->key.is(COVENANT)))
            event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".covenant_fangs"));
    }
}
