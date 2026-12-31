package dev.theancientsouls.abyss.heroes;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class ExpeditionHeroes {
    private ExpeditionHeroes() {}
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final String COOLDOWN=MOD_ID+":campaign_relic";
    private static final String PAID=MOD_ID+":campaign_paid";
    private static final String PENDING=MOD_ID+":pending_relics";

    // The city index is saved by the gate. Do not reorder.
    public enum Hero {
        GENERAL("ironwall_general","ironwall_badge",260,9,10),
        PRIEST("pale_priest","pale_chime",220,8,5),
        BREAKER("siegebreaker","siege_splinter",260,11,7),
        KING("last_monarch","broken_diadem",245,9,8),
        KNIGHT("oathbound_knight","oath_shard",245,10,8),
        STAR("star_chaser","astral_arrow",220,8,6),
        MASK("faceless_hero","nameless_mask",230,9,6),
        KEEPER("grave_keeper","tomb_key",255,9,8);

        public final String id;
        final int health,damage,armor;
        final DeferredItem<Item> relic,token;
        private final Supplier<EntityType<ExpeditionHero>> type;

        Hero(String id,String token,int health,int damage,int armor) {
            this.id=id;
            this.health=health;
            this.damage=damage;
            this.armor=armor;
            relic=ITEMS.registerItem(token,p->Accessories.neckCharm(p.fireResistant(),token));
            this.token=ITEMS.registerSimpleItem(id+"_remnant",new Item.Properties().fireResistant());
            type=TYPES.register(id,key->EntityType.Builder.<ExpeditionHero>of(
                    (t,level)->new ExpeditionHero(t,level,this),MobCategory.MONSTER)
                    .noSave().noSummon().sized(1.18f,2.85f).eyeHeight(2.45f).clientTrackingRange(10)
                    .updateInterval(2).build(key.toString()));
        }

        public EntityType<ExpeditionHero> type() { return type.get(); }
    }

    private static final Hero[] TYPES_BY_CITY=Hero.values();

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener((EntityAttributeCreationEvent e)->{
            for (var h:TYPES_BY_CITY) e.put(h.type(),Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH,h.health).add(Attributes.ATTACK_DAMAGE,h.damage)
                    .add(Attributes.ARMOR,h.armor).add(Attributes.MOVEMENT_SPEED,.30)
                    .add(Attributes.KNOCKBACK_RESISTANCE,.95).add(Attributes.FOLLOW_RANGE,64)
                    .add(Attributes.STEP_HEIGHT,1).build());
        });
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.COMBAT) for (var h:TYPES_BY_CITY) e.accept(h.relic.get());
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) for (var h:TYPES_BY_CITY) e.accept(h.token.get());
        });
        AbyssGates.bindHeroes(ExpeditionHeroes::create);
        AbyssGates.bindHeroRewards(ExpeditionHeroes::reward);
    }

    public static ExpeditionHero create(ServerLevel level,BlockPos feet,int hero) {
        if (hero<0 || hero>=TYPES_BY_CITY.length) throw new IllegalArgumentException("Unknown expedition hero "+hero);
        var mob=TYPES_BY_CITY[hero].type().create(level);
        if (mob==null) throw new IllegalStateException("Cannot create expedition hero");
        mob.place(feet);
        return mob;
    }

    static void reward(Mob boss,int index,List<ServerPlayer> players) {
        if (!(boss instanceof ExpeditionHero hero) || hero.hero().ordinal()!=index
                || boss.getPersistentData().getBoolean(PAID)) return;
        boss.getPersistentData().putBoolean(PAID,true);
        for (var p:players.stream().distinct().toList()) queue(p,index,1);
    }

    public static void queue(ServerPlayer p,int index,int count) {
        var saved=PlayerState.permanent(p);
        var queue=saved.getCompound(PENDING);
        var hero=TYPES_BY_CITY[index];
        var key=hero.id;
        for (String id:List.of(key,key+"_remnant"))
            queue.putInt(id,Math.clamp((long)Math.max(0,queue.getInt(id))+count,0,Integer.MAX_VALUE));
        saved.put(PENDING,queue);
        deliver(p);
        if (queue.contains(key) || queue.contains(key+"_remnant"))
            p.sendSystemMessage(net.minecraft.network.chat.Component.translatable("hero."+MOD_ID+".full",
                    (queue.contains(key)?hero.relic:hero.token).get().getDescription()));
    }

    /** Defer instead of leaving unique personal rewards where other players or hoppers can collect them. */
    @SubscribeEvent public static void retry(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.tickCount%40==0
                && PlayerState.permanent(p).contains(PENDING)) deliver(p);
    }

    static void deliver(ServerPlayer p) {
        if (!p.isAlive() || p.isRemoved() || p.isSpectator() || p.isCreative()) return;
        var saved=PlayerState.permanent(p);
        var queue=saved.getCompound(PENDING);
        for (var h:TYPES_BY_CITY) for(int index=0;index<2;index++) {
            var key=index==0?h.id:h.id+"_remnant";
            int n=queue.getInt(key);
            if (n<=0) continue;
            var stack=(index==0?h.relic:h.token).toStack();
            if (!p.getInventory().add(stack)) continue;
            if (n==1) queue.remove(key);
            else queue.putInt(key,n-1);
        }
        if (queue.isEmpty()) saved.remove(PENDING);
    }

    @SubscribeEvent public static void source(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent e) {
        for (var h:TYPES_BY_CITY) if (e.getItemStack().is(h.token.get())) {
            e.getToolTip().add(net.minecraft.network.chat.Component.translatable("hero."+MOD_ID+".source."+h.id));
            return;
        }
    }

    @SubscribeEvent public static void relic(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getNewDamage()<=0 || !p.isAlive()
                || p.isCreative() || p.isSpectator() || !(event.getSource().getEntity() instanceof Enemy enemy)) return;
        long now=p.serverLevel().getServer().overworld().getGameTime();
        var data=PlayerState.permanent(p);
        if (data.getLong(COOLDOWN)>now) return;
        for (var h:TYPES_BY_CITY) if (Accessories.wearsNeck(p,h.relic.getId())) {
            data.putLong(COOLDOWN,now+300);
            switch(h) {
                case GENERAL -> p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,65,0));
                case PRIEST -> p.addEffect(new MobEffectInstance(MobEffects.REGENERATION,75,1));
                case BREAKER -> p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,55,0));
                case KING -> p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,90,0));
                case KNIGHT -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,65,1));
                case STAR -> p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,100,0));
                case MASK -> {
                    if (enemy instanceof Mob mob) mob.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,70,1),p);
                }
                case KEEPER -> {
                    if (enemy instanceof Mob mob) mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,65,2),p);
                }
            }
            return;
        }
    }
}
