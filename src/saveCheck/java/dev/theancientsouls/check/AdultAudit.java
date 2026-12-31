package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.curse.retinue.Retinue;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.land.LandPredator;
import dev.theancientsouls.end.devourer.AstralDevourer;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.illager.king.WarKing;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.joml.Quaternionf;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.check.SaveCheck.expect;

/** -PverifySave=bestiary -PadultAudit. Never spawn or tick the isolated subjects. */
final class AdultAudit extends Screen {
    private static AdultAudit screen;
    private static final int BACKGROUND=0xff545961;
    private static final List<String> VIEWS=List.of("front","turn","action");
    private static final boolean ARMORED=Boolean.getBoolean("tas.armoredAudit");
    private static final List<String> OUTFITS=List.of("abyss_vanguard","abyss_cantor",
            "illager_captain","illager_knight","illager_tamer","illager_archmage","illager_general",
            "redgold_chief","bloodfang_chief","ash_chief","blackrock_chief","furnace_chief",
            "grave_guard","cairnguard","iskar","volkar","celos");
    private static CompletableFuture<Map<String,Map<EquipmentSlot,ItemStack>>> outfits;
    private final List<Subject> models=new ArrayList<>();
    private final List<String> failures=new ArrayList<>();
    private int next, captured, checked;

    private record Subject(String id,EntityType<?> type,boolean baby) {
        String name() { return (ARMORED?"armored_":baby?"baby_":"adult_")+id; }
    }

    private AdultAudit(Minecraft mc) {
        super(Component.literal("Model audit"));
        if (ARMORED) {
            for (String id:OUTFITS) models.add(new Subject(id,outfitType(id),false));
            return;
        }
        for (var entry:Bestiary.entries()) {
            var key=BuiltInRegistries.ENTITY_TYPE.getKey(entry.type());
            if (!key.getNamespace().equals(MOD_ID) && !List.of("iskar","volkar","celos").contains(entry.id())) continue;
            models.add(new Subject(entry.id(),entry.type(),false));
            if (entry.type()==AstralDevourer.TYPE.get()) {
                for (String part:List.of("head","tail"))
                    models.add(new Subject(entry.id()+"_"+part,entry.type(),false));
            }
            // Include vanilla ageable mobs as well as the mod's independent growth system.
            if (entry.type().create(mc.level) instanceof Mob probe) {
                probe.setBaby(true);
                if (probe.isBaby()) models.add(new Subject(entry.id(),entry.type(),true));
            }
        }
        models.add(new Subject("grave_guard",Retinue.GUARD.get(),false));
        models.add(new Subject("war_king_mirage",WarKing.MIRAGE.get(),false));
    }

    static boolean tick(Minecraft mc) {
        if (screen==null) {
            if (mc.screen!=null || mc.getOverlay()!=null) return false;
            if (ARMORED) {
                if (outfits==null) {
                    var server=mc.getSingleplayerServer();
                    var uuid=mc.player.getUUID();
                    outfits=server.submit(()->{
                        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"disposable models only");
                        var player=server.getPlayerList().getPlayer(uuid);
                        var result=new HashMap<String,Map<EquipmentSlot,ItemStack>>();
                        for (String id:OUTFITS) result.put(id,outfit(player,id));
                        return result;
                    });
                }
                if (!outfits.isDone()) return false;
                outfits.join();
            }
            screen=new AdultAudit(mc);
            mc.setScreen(screen);
            return false;
        }
        expect(mc.screen==screen,"audit screen replaced");
        if (screen.next<screen.models.size()*VIEWS.size()) return false;
        System.out.println("ADULT_SUMMARY models="+screen.models.size()+" babies="+
                screen.models.stream().filter(Subject::baby).count()+" shots="+screen.captured+
                " material_checks="+screen.checked+" failed="+screen.failures);
        mc.setScreen(null);
        expect(screen.failures.isEmpty() && screen.captured==screen.next && screen.checked>0,
                "model audit "+screen.failures);
        return true;
    }

    private static EntityType<?> outfitType(String id) {
        return id.equals("grave_guard")?Retinue.GUARD.get():Bestiary.byId(id).type();
    }

    // Use the production kit methods and join-time modular gear conversion on the server thread.
    // No spawns, join events, loot, owner data changes or world ticks are needed for a loadout.
    private static Map<EquipmentSlot,ItemStack> outfit(ServerPlayer player,String id) {
        var world=player.serverLevel();
        var mob=(Mob)outfitType(id).create(world);
        expect(mob!=null && !mob.isAddedToLevel(),id);
        mob.getRandom().setSeed(37);
        try {
            if (id.startsWith("illager_")) {
                invoke(mob,"arm",new Class<?>[0]);
            } else if (id.startsWith("abyss_")) {
                invoke(mob,"guard",new Class<?>[]{BlockPos.class,BlockPos.class},player.blockPosition(),player.blockPosition());
            } else if (id.equals("grave_guard")) {
                invoke(mob,"bind",new Class<?>[]{ServerPlayer.class,int.class,long.class},player,0,world.getGameTime()+200);
            } else if (id.equals("cairnguard")) {
                invoke(mob,"populateDefaultEquipmentSlots",new Class<?>[]{RandomSource.class,DifficultyInstance.class},
                        mob.getRandom(),world.getCurrentDifficultyAt(player.blockPosition()));
            } else if (id.equals("iskar")) {
                // Bosses.createGuardian issues vanilla templates before GearPolicy rolls the boss pool.
                mob.getPersistentData().putBoolean(MOD_ID+":boss",true);
                mob.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.IRON_SWORD));
                mob.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
            }
            // Chiefs carry their full kit from construction. Volkar and Celos use adornments only.
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Equipment setup "+id,ex);
        }
        GearPolicy.outfit(new EntityJoinLevelEvent(mob,world,false));
        var slots=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        for (var slot:EquipmentSlot.values()) {
            var stack=mob.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            expect(!GearPolicy.disabled(stack),"disabled equipment "+id+" "+slot);
            slots.put(slot,stack.copy());
        }
        boolean chief=id.endsWith("_chief");
        boolean unarmed=id.equals("celos") || id.equals("volkar");
        expect(slots.containsKey(EquipmentSlot.MAINHAND)==!unarmed &&
                slots.containsKey(EquipmentSlot.CHEST)==chief &&
                slots.containsKey(EquipmentSlot.HEAD)==(chief || id.startsWith("illager_") || id.startsWith("abyss_") || id.equals("iskar")) &&
                slots.containsKey(EquipmentSlot.OFFHAND)==(chief || id.startsWith("abyss_") || id.equals("cairnguard")
                        || id.startsWith("illager_") && !id.equals("illager_captain")),"field kit "+id+" "+slots);
        if (chief || id.startsWith("abyss_") || id.equals("iskar"))
            expect(Equipment.isEquipment(slots.get(EquipmentSlot.HEAD)),"modular helmet "+id);
        System.out.println("ARMORED_KIT "+id+" "+slots);
        return slots;
    }

    private static void invoke(Mob mob,String name,Class<?>[] signature,Object... args) throws ReflectiveOperationException {
        var method=mob.getClass().getDeclaredMethod(name,signature);
        method.setAccessible(true);
        method.invoke(mob,args);
    }

    // Only the disposable client samples receive the same data fields normally set by server packets.
    @SuppressWarnings("unchecked")
    private static <T> void sync(Entity model,String field,T value) throws ReflectiveOperationException {
        var key=model.getClass().getDeclaredField(field);
        key.setAccessible(true);
        model.getEntityData().set((EntityDataAccessor<T>)key.get(null),value);
    }

    private Entity sample(Subject subject,boolean action) throws ReflectiveOperationException {
        var e=subject.type.create(minecraft.level);
        expect(e!=null && !e.isAddedToLevel(),subject.id);
        // Some wing and tail cycles depend on numeric entity ID, not just the animation clock.
        e.setId(37);
        e.setUUID(new UUID(0,37));
        e.tickCount=action?17:0;
        e.setOnGround(!action);
        e.setYRot(0);
        e.yRotO=0;
        e.setXRot(action?18:0);
        e.xRotO=e.getXRot();
        e.xo=e.getX();
        e.yo=e.getY();
        e.zo=e.getZ()-(action?.45:0);
        if (e instanceof Mob mob) {
            mob.getRandom().setSeed(37);
            var entry=Bestiary.byId(subject.id);
            if (entry!=null) Bestiary.configure(entry,mob);
            if (ARMORED) {
                outfits.join().get(subject.id).forEach((slot,item)->mob.setItemSlot(slot,item.copy()));
                // Vindicators reveal their weapons only in combat.
                mob.setAggressive(action);
                if (List.of("iskar","volkar","celos").contains(subject.id))
                    expect(GuardianIdentity.isGuardian(mob),"missing crown layer "+subject.id);
            }
            mob.setBaby(subject.baby);
            expect(mob.isBaby()==subject.baby,"age "+subject.id);
            mob.yBodyRotO=mob.yBodyRot=0;
            mob.yHeadRotO=mob.yHeadRot=action?28:0;
            if (action) {
                mob.setDeltaMovement(0,.16,.35);
                mob.attackAnim=mob.oAttackAnim=.5f;
                for (int i=0;i<4;i++) mob.walkAnimation.update(.85f,1);
            }
        }
        if (e instanceof AstralDevourer part) {
            boolean head=subject.id.endsWith("_head"), tail=subject.id.endsWith("_tail");
            sync(e,"FORM",(byte)(head?1:tail?2:0));
            expect(part.head()==head && part.tail()==tail,"segment "+subject.id);
            if (action) sync(e,"CAST",(byte)1);
        }
        if (action && !subject.baby) {
            if (e instanceof DelveBoss boss) boss.setWindup(16);
            if (e instanceof LandPredator predator) sync(e,"POSTURE",(byte)((predator.prime()?32:0)|10));
            // Packed poses store the move ordinal above the low byte of elapsed ticks.
            switch (e.getClass().getSimpleName()) {
                case "RedcragDrake" -> sync(e,"FLIGHT",(byte)2);
                case "FlightMount" -> sync(e,"AIR",true);
                case "ElementalDrake" -> sync(e,"FLIGHT",true);
                case "VoidDragon" -> sync(e,"POSTURE",(byte)2);
                case "ExpeditionHero" -> sync(e,"STANCE",2);
                case "SoulFragment" -> sync(e,"STATE",(1<<8)|12);
                case "GoldenSovereign" -> sync(e,"POSE",(2<<8)|14);
                case "WarKing","UndeadKing" -> sync(e,"POSE",(1<<8)|14);
                case "KingMirage" -> sync(e,"AGE",10);
                case "EndLegion" -> sync(e,"MOVE",(1<<8)|9);
                case "EasternBeast" -> sync(e,"ACTION",12);
                case "WesternBoss" -> sync(e,"POSE",12);
                case "CursedHost" -> sync(e,"CAST",10);
                case "WildGuardian" -> sync(e,"BEAT",12);
            }
        }
        return e;
    }

    private void fail(String name,String kind,Throwable ex) {
        failures.add(name+"/"+kind);
        System.err.println("ADULT_FAILURE "+name+" "+kind+" "+ex);
    }

    private void materials(String name,Entity e,String view) {
        if (!(e instanceof Mob mob)) return; // Mirage uses the War King's rig.
        try {
            if (GuardianIdentity.isGuardian(mob)) {
                if (!view.equals("front")) return; // guardian() checks nine poses of the custom layer.
                MobPixelCheck.guardian(minecraft,mob);
            } else {
                var renderer=minecraft.getEntityRenderDispatcher().getRenderer(mob);
                if (!InventoryMenu.BLOCK_ATLAS.equals(renderer.getTextureLocation(mob))) return;
                MobPixelCheck.alternate(minecraft,mob);
            }
            checked++;
        } catch (RuntimeException | AssertionError ex) {
            // A bad crop in the baseline shouldn't prevent collecting every other image.
            fail(name,"material",ex);
        }
    }

    private void draw(Entity e,String view,PoseStack pose,MultiBufferSource source) {
        float angle=switch(view) {
            case "turn" -> -106;
            case "action" -> 39;
            default -> -18;
        };
        pose.mulPose(new Quaternionf().rotateX((float)Math.toRadians(192)).rotateY((float)Math.toRadians(angle)));
        minecraft.getEntityRenderDispatcher().getRenderer(e).render(e,0,1,pose,source,LightTexture.FULL_BRIGHT);
        expect(pose.clear(),"unbalanced pose stack");
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        if (next>=models.size()*VIEWS.size() || minecraft.getOverlay()!=null) return;
        var subject=models.get(next/VIEWS.size());
        String view=VIEWS.get(next%VIEWS.size());
        String name=subject.name()+"_"+view;
        next++;
        g.fill(0,0,width,height,-700,BACKGROUND);
        g.flush();
        Lighting.setupForEntityInInventory();
        try {
            var e=sample(subject,view.equals("action"));
            materials(name,e,view);
            var bounds=new Bounds();
            draw(e,view,new PoseStack(),bounds);
            float w=bounds.maxX-bounds.minX,h=bounds.maxY-bounds.minY;
            expect(w>0 && h>0 && Float.isFinite(w+h),"empty or invalid geometry");
            float scale=Math.min((width-18f)/w,(height-18f)/h);
            var pose=new PoseStack();
            pose.translate(width*.5f,height*.5f,100);
            pose.scale(scale,scale,-scale);
            pose.translate(-(bounds.minX+bounds.maxX)*.5f,-(bounds.minY+bounds.maxY)*.5f,0);
            draw(e,view,pose,g.bufferSource());
            g.flush();
            // Capture immediately, before toasts, cursor overlays and pause menus.
            try (var image=Screenshot.takeScreenshot(minecraft.getMainRenderTarget())) {
                var dir=Files.createDirectories(minecraft.gameDirectory.toPath().resolve("screenshots"));
                image.writeToFile(dir.resolve(name+".png"));
                captured++;
                int px=image.getWidth(),py=image.getHeight(),count=0,edge=0;
                int bg=image.getPixelRGBA(0,0)&0xffffff;
                for (int y=0;y<py;y++) for (int x=0;x<px;x++) {
                    if ((image.getPixelRGBA(x,y)&0xffffff)==bg) continue;
                    count++;
                    if (x<4 || y<4 || x>=px-4 || y>=py-4) edge++;
                }
                System.out.println("ADULT_MODEL "+name+" vertices="+bounds.count+
                        " hash="+Long.toUnsignedString(bounds.hash,16)+" width="+w+" height="+h+
                        " pixels="+count+" edge="+edge+" sorted="+bounds.sortedHash());
                expect(px>=640 && py>=480 && count>300 && edge==0,"empty or clipped model");
            }
        } catch (ReflectiveOperationException | RuntimeException | IOException | AssertionError ex) {
            fail(name,"render",ex);
        } finally {
            Lighting.setupFor3DItems();
        }
    }

    /** Hash only submitted geometry. Atlas locations can legitimately change when other skins are edited. */
    private static final class Bounds implements MultiBufferSource,VertexConsumer {
        float minX=Float.POSITIVE_INFINITY,minY=Float.POSITIVE_INFINITY;
        float maxX=Float.NEGATIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY;
        long hash=0xcbf29ce484222325L;
        // Equipment layers can be submitted in a different order across JVMs.
        // Keep the original order-sensitive trace and also compare the multiset of positions.
        private long[] points=new long[1024];
        private String sortedHash() {
            java.util.Arrays.sort(points,0,count);
            long result=0xcbf29ce484222325L;
            for (int i=0;i<count;i++) result=(result ^ points[i])*0x100000001b3L;
            return Long.toUnsignedString(result,16);
        }
        int count;

        @Override public VertexConsumer getBuffer(RenderType type) {
            if (!ARMORED) return this;
            // The archmage's enchanted book combines glint and base consumers. Vanilla
            // rejects duplicate delegates, even when this pass only measures positions.
            return new VertexConsumer() {
                @Override public VertexConsumer addVertex(float x,float y,float z) {
                    Bounds.this.addVertex(x,y,z);
                    return this;
                }
                @Override public VertexConsumer setColor(int r,int g,int b,int a) { return this; }
                @Override public VertexConsumer setUv(float u,float v) { return this; }
                @Override public VertexConsumer setUv1(int u,int v) { return this; }
                @Override public VertexConsumer setUv2(int u,int v) { return this; }
                @Override public VertexConsumer setNormal(float x,float y,float z) { return this; }
            };
        }
        private void mix(float value) {
            hash=(hash ^ Math.round(value*100000f))*0x100000001b3L;
        }
        @Override public VertexConsumer addVertex(float x,float y,float z) {
            minX=Math.min(x,minX);
            maxX=Math.max(x,maxX);
            minY=Math.min(y,minY);
            maxY=Math.max(y,maxY);
            if (count==points.length) points=java.util.Arrays.copyOf(points,count*2);
            long point=(0xcbf29ce484222325L ^ Math.round(x*100000f))*0x100000001b3L;
            point=(point ^ Math.round(y*100000f))*0x100000001b3L;
            points[count]=(point ^ Math.round(z*100000f))*0x100000001b3L;
            mix(x);
            mix(y);
            mix(z);
            count++;
            return this;
        }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) { return this; }
        @Override public VertexConsumer setUv(float u,float v) { return this; }
        @Override public VertexConsumer setUv1(int u,int v) { return this; }
        @Override public VertexConsumer setUv2(int u,int v) { return this; }
        @Override public VertexConsumer setNormal(float x,float y,float z) { return this; }
    }
}
