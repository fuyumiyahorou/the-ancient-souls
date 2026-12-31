package dev.theancientsouls.myth.drakes;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.drakes.ElementalDrakes.*;

import dev.theancientsouls.myth.mount.FlightMounts;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The clutch, not a nearby player, owns the timer and the reserved hatchling UUID. */
@EventBusSubscriber(modid=MOD_ID)
public final class DrakeEgg extends Block implements EntityBlock {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,MOD_ID);
    private static final List<Supplier<DrakeEgg>> SHELLS=List.of(shell(0),shell(1),shell(2));
    private static final Supplier<BlockEntityType<Clutch>> CLUTCH=ENTITIES.register("drake_clutch",()->
            BlockEntityType.Builder.of(Clutch::new,block(0),block(1),block(2)).build(null));
    private static final VoxelShape SHAPE=box(2,0,2,14,15,14);
    public static final int DURATION=6000;
    private final int species;

    private DrakeEgg(int species) {
        super(Properties.of().strength(1.5f,6).noOcclusion().pushReaction(PushReaction.BLOCK));
        this.species=species;
    }
    private static Supplier<DrakeEgg> shell(int i) {
        return BLOCKS.register(SPECIES.get(i)+"_egg",()->new DrakeEgg(i));
    }
    public static DrakeEgg block(int i) { return SHELLS.get(i).get(); }
    public static Item item(int i) { return block(i).asItem(); }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        for (int i=0;i<3;i++) {
            int kind=i;
            ITEMS.register(SPECIES.get(i)+"_egg",()->new BlockItem(block(kind),new Item.Properties().stacksTo(1).fireResistant()) {
                @Override public InteractionResult place(BlockPlaceContext context) {
                    if (context.getPlayer()==null || context.getPlayer() instanceof FakePlayer) return InteractionResult.FAIL;
                    return super.place(context);
                }
            });
        }
    }

    /** UUID bit outside the version/variant fields keeps old wild individuals' sex stable across saves. */
    public static boolean female(Mob mob) { return (mob.getUUID().getLeastSignificantBits()&1L)==0; }

    @SubscribeEvent public static void drops(LivingDropsEvent e) {
        if (!(e.getEntity() instanceof Mob mob) || !e.isRecentlyHit() || mob.isBaby() || !female(mob)
                || !(mob.level() instanceof ServerLevel level)) return;
        int i=breedingSpecies(mob);
        if (i<0 || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)
                || mob.getPersistentData().getBoolean(MOD_ID+":drake_egg_dropped")) return;
        mob.getPersistentData().putBoolean(MOD_ID+":drake_egg_dropped",true);
        var drop=new ItemEntity(level,mob.getX(),mob.getY()+.35,mob.getZ(),new ItemStack(item(i)));
        drop.setDefaultPickUpDelay();
        e.getDrops().add(drop);
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent e) {
        if (e.getItemStack().getItem() instanceof BlockItem b && b.getBlock() instanceof DrakeEgg)
            e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".drake_clutch"));
    }

    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        return SHAPE;
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) { return new Clutch(pos,state); }

    @Override public void setPlacedBy(Level world,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack) {
        if (world instanceof ServerLevel level && placer instanceof ServerPlayer p && !(p instanceof FakePlayer)
                && level.getBlockEntity(pos) instanceof Clutch clutch) clutch.start(level,p.getUUID());
    }

    @Override protected void tick(BlockState state,ServerLevel level,BlockPos at,RandomSource random) {
        if (level.getBlockEntity(at) instanceof Clutch clutch && clutch.advance(level,species)) level.scheduleTick(at,this,20);
    }

    public static final class Clutch extends BlockEntity {
        private UUID owner,child;
        private int remaining=DURATION;
        private boolean spawning;
        Clutch(BlockPos at,BlockState state) { super(CLUTCH.get(),at,state); }
        public UUID owner() { return owner; }
        public UUID child() { return child; }
        public int remaining() { return remaining; }

        void start(ServerLevel level,UUID player) {
            if (owner!=null || isRemoved()) return;
            owner=player;
            child=UUID.randomUUID();
            setChanged();
            level.scheduleTick(worldPosition,getBlockState().getBlock(),20);
        }

        boolean advance(ServerLevel level,int i) {
            if (owner==null || child==null || spawning || isRemoved() || level.getBlockEntity(worldPosition)!=this
                    || !getBlockState().is(block(i))) return false;
            if (remaining>0) {
                remaining=Math.max(0,remaining-20);
                setChanged();
                if (remaining>0) return true;
            }
            spawning=true;
            try {
                if (level.getEntity(child)==null) {
                    var baby=FlightMounts.hatch(level,SPECIES.get(i),owner);
                    if (baby==null) return true;
                    baby.setUUID(child);
                    baby.moveTo(worldPosition.getX()+.5,worldPosition.getY()+1,worldPosition.getZ()+.5,0,0);
                    var box=baby.getBoundingBox();
                    if (box.maxY>level.getMaxBuildHeight() || !level.getWorldBorder().isWithinBounds(box)
                            || !level.hasChunksAt(worldPosition.offset(-2,0,-2),worldPosition.offset(2,3,2))
                            || !level.noCollision(baby,box)
                            || !level.getEntities(baby,box,e->e.isAlive() && e.isPickable() && !e.isSpectator()).isEmpty()
                            || !level.addFreshEntity(baby)) return true;
                }
                if (level.getBlockEntity(worldPosition)==this) level.removeBlock(worldPosition,false);
                return false;
            } finally { spawning=false; }
        }

        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider lookup) {
            super.saveAdditional(tag,lookup);
            if (owner!=null && child!=null) {
                tag.putUUID("Owner",owner);
                tag.putUUID("Hatchling",child);
                tag.putInt("Remaining",remaining);
            }
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider lookup) {
            super.loadAdditional(tag,lookup);
            if (tag.hasUUID("Owner") && tag.hasUUID("Hatchling")) {
                owner=tag.getUUID("Owner");
                child=tag.getUUID("Hatchling");
                remaining=Math.clamp(tag.getInt("Remaining"),0,DURATION);
            }
        }
    }
}
