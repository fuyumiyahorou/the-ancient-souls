package dev.theancientsouls.check;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@Mod("tas_save_check")
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
public final class SaveCheck {
    private static final String MODE = System.getProperty("tas.saveCheck", "");
    private static final boolean DUO = MODE.equals("duohost") || MODE.equals("duoguest");
    private static final boolean STREAM = MODE.equals("stream");
    private static final boolean OASIS = MODE.equals("oasis");
    private static final boolean REPAIRS = MODE.equals("repairs");
    private static final boolean SERVICE = MODE.equals("service");
    private static final boolean RESCUE = MODE.equals("rescue");
    private static final boolean SMITH = MODE.equals("smith");
    private static final boolean GUIDE = MODE.equals("guide");
    private static final boolean BALANCE = MODE.equals("balance");
    private static final boolean RUNES = MODE.equals("runes");
    private static final boolean REALMS = MODE.equals("realms"), REALM_BOSS = MODE.equals("realmboss");
    private static final boolean DELVE = MODE.equals("delve"), DELVE_BOSS = MODE.equals("delveboss"), SOVEREIGN = MODE.equals("sovereign"),
            MARSHAL = MODE.equals("marshal"), DRAGON_KING = MODE.equals("dragonking"), EAST_ART = MODE.equals("east"), WESTERN_BOSS = MODE.equals("westernboss"), VOID_NEST = MODE.equals("voidnest"), DRAGON_RITUAL = MODE.equals("dragonritual"), LEGION_ART = MODE.equals("legionart"), LAND_PREDATORS = MODE.equals("landpredators"), WATER_PREDATORS = MODE.equals("waterpredators"), HOST_ART = MODE.equals("hostart"), INFERNAL_WILD = MODE.equals("infernalwild");
    private static final boolean LURKER = MODE.equals("lurker"), EXPEDITION = MODE.equals("expedition"), MOUNTS = MODE.equals("mounts"), DEVOURER = MODE.equals("devourer"), ARMORBENCH = MODE.equals("armorbench"), WILDMYTHS = MODE.equals("wildmyths"), FRAGMENT = MODE.equals("fragment"), ABYSSHEROES = MODE.equals("abyssheroes"), ABYSS = MODE.equals("abyss"), ISLANDS = MODE.equals("islands"), DEPOSITS = MODE.equals("deposits"), FRONTIER = MODE.equals("frontier"), DIRECT_SLEEP = MODE.equals("directsleep"), PASSAGES = MODE.equals("passages"), LEGACY_RANGES = MODE.equals("legacyranges"), JOURNAL = MODE.equals("journal"), TOMB = MODE.equals("tomb"), DENS = MODE.equals("dens");
    private static final boolean PART_BENCH = MODE.equals("partbench");
    private static final boolean REGIONS = MODE.equals("regions");
    private static final boolean BRIDGES = MODE.equals("bridges");
    private static final boolean TRAUMA = MODE.equals("trauma");
    private static final boolean ORES = MODE.equals("orebase") || MODE.equals("ores");
    private static final boolean WITHOUT_MOD = MODE.equals("cavesbase") || MODE.equals("seed") || MODE.equals("baseline") || MODE.equals("orebase");
    private static final boolean CAMP_SOAK = MODE.equals("campsoak");
    private static final boolean SOURCES = MODE.equals("sourcecheck");
    private static final boolean PROGRESSION = MODE.equals("progression");
    private static final boolean EVENTS = MODE.equals("events");
    private static final boolean EVENT_BENCH = MODE.equals("eventbench");
    private static final boolean ALIGNMENT = MODE.equals("alignment");
    private static final boolean EXPERIENCE = java.util.Set.of("controls","cargo","temper","sounds","cold").contains(MODE);
    private static final boolean MAP_TEST = java.util.Set.of("cartography","maplock","mapbench","maplegacy","trailui","battleui","layoutui","pressureui").contains(MODE);
    private static final boolean OLD_MAP = "0.43.0".equals(System.getProperty("tas.legacyRelease"));
    private static final boolean PLAY_47 = java.util.Set.of("food531","honing53","gear52","audit52","listen51","pressure51","trail51","stops50","trail50","skills49","bag48","hud47","art47","belt47","sort47","assembly47").contains(MODE);
    private static final boolean PREVIEW_46 = java.util.Set.of("bestiary","ride46","upgrade46").contains(MODE);
    private static final boolean FIELD = PLAY_47 || MODE.startsWith("caves") || PREVIEW_46 || MAP_TEST || ALIGNMENT || EXPERIENCE || EVENT_BENCH || EVENTS || PROGRESSION || REALMS || REALM_BOSS || DELVE || DELVE_BOSS || SOVEREIGN || MARSHAL || DRAGON_KING || EAST_ART || WESTERN_BOSS || VOID_NEST || DRAGON_RITUAL || LEGION_ART || LAND_PREDATORS || WATER_PREDATORS || HOST_ART || INFERNAL_WILD || LURKER || EXPEDITION || MOUNTS || DEVOURER || ARMORBENCH || WILDMYTHS || FRAGMENT || ABYSSHEROES || ABYSS || ISLANDS || DEPOSITS || FRONTIER || DIRECT_SLEEP || PASSAGES || LEGACY_RANGES || JOURNAL || PART_BENCH || REGIONS || SOURCES || CAMP_SOAK || TOMB || DENS || BRIDGES || TRAUMA || OASIS || STREAM || REPAIRS || SERVICE || RESCUE || RUNES || BALANCE || GUIDE || SMITH;
    private static final boolean RANGES = FIELD && Boolean.getBoolean("tas.ranges");
    private static final boolean VILLAGES = MODE.equals("villages");
    private static final boolean RECORDS = MODE.equals("records");
    private static final boolean PEEK = MODE.equals("packpeek");
    private static final boolean GUARDIANS = MODE.equals("guardians");
    private static final boolean YEAR = MODE.equals("year");
    private static final boolean GROWTH = MODE.equals("growth");
    private static final boolean SITES = MODE.equals("sites");
    private static final boolean TOR = MODE.equals("tor");
    private static final boolean THORNHORN = MODE.equals("thornhorn");
    private static final boolean AETHER = MODE.equals("aether");
    private static final boolean PENDANT = MODE.equals("pendant");
    private static final boolean REOPEN = MODE.equals("upgrade46") && !"0.45.1".equals(System.getProperty("tas.legacyRelease"))
            || MODE.equals("maplegacy") && !OLD_MAP || GUARDIANS && Boolean.getBoolean("tas.guardianAudit")
            || FIELD && !MODE.equals("pressure51") && !MODE.equals("stops50") && !REALM_BOSS && !DELVE_BOSS && !SOVEREIGN && !MARSHAL && !DRAGON_KING && !EAST_ART && !WESTERN_BOSS && !VOID_NEST && !DRAGON_RITUAL && !LEGION_ART && !LAND_PREDATORS && !WATER_PREDATORS && !HOST_ART && !INFERNAL_WILD && !LURKER && !DIRECT_SLEEP && !PASSAGES && !FRONTIER && Boolean.getBoolean("tas.fieldAudit")
            || VILLAGES && Boolean.getBoolean("tas.villageAudit")
            || RECORDS && Boolean.getBoolean("tas.recordAudit")
            || YEAR && Boolean.getBoolean("tas.yearAudit")
            || GROWTH && Boolean.getBoolean("tas.growthAudit")
            || SITES && Boolean.getBoolean("tas.siteAudit")
            || THORNHORN && Boolean.getBoolean("tas.thornhornAudit")
            || AETHER && Boolean.getBoolean("tas.aetherAudit")
            || PENDANT && Boolean.getBoolean("tas.pendantAudit");
    private static final boolean MELEE = MODE.equals("melee");
    private static final boolean WORKSHOP = MODE.equals("workshop");
    private static final boolean WORKSHOP_AUDIT = WORKSHOP && Boolean.getBoolean("tas.workshopAudit");
    private static final boolean DRAKES = MODE.equals("drakes");
    private static final boolean DRAGON_AUDIT = DRAKES && Boolean.getBoolean("tas.drakeAudit");
    private static final boolean OPENING = MODE.equals("opening");
    private static final boolean REVIEW = MODE.equals("review");
    private static final boolean HABITATS = MODE.equals("habitats");
    private static final boolean WILD = MODE.equals("wild");
    private static final boolean CULLING = MODE.equals("culling");
    private static final boolean SCALE = MODE.equals("scale");
    private static final boolean MYTHS = MODE.equals("myths");
    private static final boolean ECOLOGY = MODE.equals("ecology") || MYTHS || HABITATS || SCALE || WILD || CULLING;
    private static final boolean KIT = MODE.equals("kit");
    private static final boolean KIT_SAVE = MODE.startsWith("kit") && !KIT;
    private static final boolean ORIGINS = MODE.equals("origins");
    private static final boolean EXPLORE = MODE.equals("explore");
    private static final boolean BENCHMARK = MODE.equals("baseline") || MODE.equals("bench");
    static final String WORLD_LABEL = "TAS disposable upgrade fixture";
    private static int ticks, entered, stage;
    private static boolean opened;
    private static CompletableFuture<Void> task;
    static final BlockPos BASE = new BlockPos(-192, 103, 256);

    public SaveCheck() {
        // Reflecting over duo callbacks resolves gameplay types absent in baseline and seed runs.
        if (CAMP_SOAK) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(CampSoak.class);
        if (DUO) net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(DuoCheck.class);
    }

    static void expect(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException("TAS_CHECK_FAIL " + MODE + " " + reason);
    }

    // Five independent JVM launches, including one with the gameplay mod absent.
    @SubscribeEvent
    public static void run(ClientTickEvent.Post event) throws Exception {
        var mc = Minecraft.getInstance();
        expect(++ticks <= (CAMP_SOAK ? CampSoak.timeoutTicks() : WILD ? 18000 : ORES || DRAKES || AETHER || THORNHORN || TOR || DUO || PEEK || FIELD || VILLAGES || RECORDS || GUARDIANS || YEAR || GROWTH || SITES || OPENING ? (Boolean.getBoolean("tas.huntingOpening") || Boolean.getBoolean("tas.ruinOpening") ? 36000 : 18000) : BENCHMARK ? RouteCheck.timeoutTicks() : EXPLORE ? 7200 : ECOLOGY ? 3600 : 1800), "timeout at " + mc.screen);
        if (mc.getOverlay() != null) return;
        if (!opened) {
            if (mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen)
                mc.setScreen(new TitleScreen(false));
            if (!mc.isGameLoadFinished() || !(mc.screen instanceof TitleScreen)) return;
            expect(!MODE.isEmpty(), "missing stage");
            if (LEGACY_RANGES || REGIONS || MODE.equals("maplegacy")) expect(RANGES, "use -Pranges with regions or maplegacy");
            expect(ModList.get().isLoaded("the_ancient_souls") != WITHOUT_MOD, "wrong mod set");
            if (!WITHOUT_MOD) {
                var release = ModList.get().getModContainerById("the_ancient_souls").orElseThrow().getModInfo().getVersion();
                expect(release.toString().equals(System.getProperty("tas.expectedRelease")), "wrong release "+release);
                System.out.println("TAS_CHECK_JAR "+MODE+" "+release);
            }
            var root = mc.gameDirectory.toPath().toRealPath();
            expect(root.endsWith("build/save-check"), "not the isolated test profile");
            String field = "tas-" + MODE + "-" + ((PLAY_47 || PREVIEW_46 || MAP_TEST || EXPERIENCE || EVENTS || PROGRESSION || PART_BENCH || REPAIRS || SERVICE || RESCUE || RUNES || BALANCE || GUIDE || SMITH) && !MODE.equals("upgrade46") && Boolean.getBoolean("tas.uiEnglish") ? "en-" : "") + (RANGES ? "ranges-" : "normal-")
                    + (DENS && Boolean.getBoolean("tas.denRidge") ? "ridge-" : "")
                    + (Boolean.getBoolean("tas.badlands") ? "mesa-" : "") + Long.getLong("tas.seedNumber",77113L) + "-";
            var reference = root.resolve(FIELD ? field+"world.txt" : VILLAGES ? "generated-villages-"+Long.getLong("tas.seedNumber",77113L)+".txt" : RECORDS ? "generated-records.txt" : GUARDIANS ? "generated-guardians.txt" : YEAR ? "generated-year-" + (Boolean.getBoolean("tas.uiEnglish") ? "en" : "zh") + ".txt" : GROWTH ? "generated-growth-" + (Boolean.getBoolean("tas.uiEnglish") ? "en" : "zh") + ".txt" : SITES ? "generated-sites-"+Long.getLong("tas.seedNumber",77113L)+".txt" : THORNHORN ? "generated-thornhorn-world.txt" : AETHER ? "generated-aether-world.txt" : PENDANT ? "generated-pendant-world.txt" :
                    WORKSHOP ? "generated-workshop-world.txt" : DRAKES ? "generated-dragon-world.txt" : KIT_SAVE ? "generated-kit-world.txt" : "generated-world.txt");
            if (DUO || PEEK || FIELD || VILLAGES || RECORDS || GUARDIANS || YEAR || GROWTH || SITES || TOR || THORNHORN || AETHER || PENDANT || MELEE || WORKSHOP || DRAKES || REVIEW || ECOLOGY || KIT) {
                boolean english = Boolean.getBoolean("tas.uiEnglish");
                String code = english ? "en_us" : "zh_cn";
                if (!mc.getLanguageManager().getSelected().equals(code)) {
                    mc.getLanguageManager().setSelected(code);
                    mc.reloadResourcePacks();
                    return;
                }
                if (PLAY_47 || MAP_TEST || PREVIEW_46 || GUIDE) {
                    boolean wide = Boolean.getBoolean("tas.mapWide");
                    mc.options.tutorialStep=net.minecraft.client.tutorial.TutorialSteps.NONE;
                    mc.options.guiScale().set(2);
                    mc.getWindow().setWindowed(wide ? 1280 : 640, wide ? 720 : 480);
                } else if (EXPERIENCE || EVENTS || PROGRESSION || english) mc.getWindow().setWindowed(640,480);
            }
            opened = true;
            mc.options.pauseOnLostFocus = false;
            // Pin both distances in the isolated profile for all three camp configurations.
            {
                mc.options.renderDistance().set(System.getProperty("tas.gallery55")!=null ? 10 : 5);
                mc.options.simulationDistance().set(5);
            }
            if (MODE.equals("duoguest")) return;
            if (MODE.equals("ledger") && Boolean.getBoolean("tas.freshLedger") || PEEK || DUO || TOR || (FIELD || VILLAGES || RECORDS || GUARDIANS || YEAR || GROWTH || SITES || THORNHORN || AETHER || PENDANT) && !REOPEN || MELEE || WORKSHOP && !WORKSHOP_AUDIT || DRAKES && !DRAGON_AUDIT || MODE.equals("seed") || MODE.equals("kitSeed") || ORES || BENCHMARK || EXPLORE || ORIGINS || OPENING || REVIEW || ECOLOGY || KIT) {
                var name = (FIELD ? field : VILLAGES ? "tas-village-" : RECORDS ? "tas-records-" : DUO ? "tas-duo-" : PEEK ? "tas-packpeek-" : GUARDIANS ? "tas-guardians-" : YEAR ? "tas-year-" : GROWTH ? "tas-growth-" : KIT ? "tas-kit-" : ECOLOGY ? "tas-ecology-" : REVIEW ? "tas-ui-" : ORIGINS || OPENING ? "tas-opening-" : EXPLORE ? "tas-explore-" : ORES ? "tas-"+MODE+"-" : BENCHMARK ? "tas-bench-" : "tas-fixture-") + System.currentTimeMillis();
                expect(!Files.exists(root.resolve("saves").resolve(name)), "world path in use");
                if (FIELD || VILLAGES || RECORDS || GUARDIANS || YEAR || GROWTH || SITES || THORNHORN || AETHER || PENDANT || WORKSHOP || DRAKES || MODE.equals("seed") || MODE.equals("kitSeed")) Files.writeString(reference, name);
                var rules = new GameRules();
                rules.getRule(GameRules.RULE_SPAWN_RADIUS).set(0, null);
                if (!OPENING && !THORNHORN && !TOR && !WILD) rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, null);
                var settings = new LevelSettings(WORLD_LABEL, GameType.SURVIVAL, false, Difficulty.HARD,
                    false, rules, WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(ORES || WILD || FIELD || VILLAGES || SITES || TOR || THORNHORN || AETHER || DRAKES || OPENING || EXPLORE ? Long.getLong("tas.seedNumber",77113L) : 77113L,true,false),
                    registry -> System.getProperty("tas.gallery55")!=null ? registry.registryOrThrow(Registries.WORLD_PRESET)
                        .getOrThrow(WorldPresets.FLAT).createWorldDimensions() : RANGES ? registry.registryOrThrow(Registries.WORLD_PRESET)
                        .get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("the_ancient_souls","great_ranges"))
                        .createWorldDimensions() : WorldPresets.createNormalWorldDimensions(registry), mc.screen);
            } else {
                var name = Files.readString(reference);
                expect(name.matches(FIELD ? field+"[0-9]+" : VILLAGES ? "tas-village-[0-9]+" : RECORDS ? "tas-records-[0-9]+" : GUARDIANS ? "tas-guardians-[0-9]+" : YEAR ? "tas-year-[0-9]+" : GROWTH ? "tas-growth-[0-9]+" : "tas-fixture-[0-9]+"), "invalid fixture name");
                mc.createWorldOpenFlows().openWorld(name, () -> expect(false, "cannot reopen world"));
            }
            return;
        }
        if (DUO) {
            DuoCheck.tick(mc, MODE.equals("duoguest"));
            return;
        }
        if ((MODE.equals("bestiary") || MODE.equals("upgrade46") || REALMS || DELVE || EXPEDITION || MOUNTS || DEVOURER || ARMORBENCH || WILDMYTHS || FRAGMENT || ABYSSHEROES || ABYSS || ISLANDS || DEPOSITS || LEGACY_RANGES || REGIONS || ALIGNMENT || MODE.equals("maplegacy") || (EVENTS || MODE.equals("caves")) && RANGES) && REOPEN && RegionalCheck.confirmFixture(mc)) return;
        if (task != null && task.isCompletedExceptionally()) task.join();
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
        if (DUO || PEEK || FIELD || VILLAGES || RECORDS || GUARDIANS || YEAR || GROWTH || SITES || TOR || THORNHORN || AETHER || PENDANT || WORKSHOP || MELEE || DRAKES || REVIEW || KIT || ECOLOGY || ORES || BENCHMARK || EXPLORE || OPENING) {
            boolean done;
            try {
                done=MODE.equals("assembly47") ? Assembly47Check.tick(mc) :
                        MODE.equals("food531") ? Food531Check.tick(mc) :
                        MODE.equals("honing53") ? Honing53Check.tick(mc) :
                        MODE.equals("gear52") ? Gear52Check.tick(mc) :
                        MODE.equals("audit52") ? Audit52Check.tick(mc) :
                        MODE.equals("listen51") ? Listen51Check.tick(mc) :
                        MODE.equals("pressure51") ? Pressure51Check.tick(mc) :
                        MODE.equals("trail51") ? Trail51Survey.tick(mc) :
                        MODE.equals("stops50") ? Stops50Check.tick(mc) :
                        MODE.equals("trail50") ? Trail50Check.tick(mc) :
                        MODE.equals("skills49") ? Skills49Check.tick(mc) :
                        MODE.equals("bag48") ? (Boolean.getBoolean("tas.perf55") ? StoragePerf55.tick(mc) : Bag48Check.tick(mc)) :
                        MODE.equals("sort47") ? Sort47Check.tick(mc) :
                        MODE.equals("hud47") ? Hud47Check.tick(mc) :
                        MODE.equals("art47") ? Art47Check.tick(mc) :
                        MODE.equals("belt47") ? Belt47Check.tick(mc) :
                        MODE.startsWith("caves") ? (System.getProperty("tas.gallery55") != null ? galleryFrame(mc) : Boolean.getBoolean("tas.survey55") ? StructureSurvey55.tick(mc) : REOPEN || Boolean.getBoolean("tas.span55") ? BiomeSpanSurvey.tick(mc) : ForestCaveSurvey.tick(mc)) :
                        MODE.equals("bestiary") ? BestiaryCheck.tick(mc,REOPEN) :
                        MODE.equals("ride46") ? Ride46Check.tick(mc) :
                        MODE.equals("upgrade46") ? Upgrade46.tick(mc,REOPEN) :
                        MODE.equals("maplegacy") ? CartographyLegacy.tick(mc,OLD_MAP,Boolean.getBoolean("tas.fieldAudit")) :
                        MODE.equals("cartography") ? CartographyCheck.tick(mc) :
                        MODE.equals("maplock") ? MapLockCheck.tick(mc) :
                        MODE.equals("mapbench") ? MapBenchmark.tick(mc) :
                        MODE.equals("pressureui") ? PressureCheck.tick(mc) :
                        MODE.equals("layoutui") ? LayoutCheck.tick(mc) :
                        MODE.equals("battleui") ? BattleCheck.tick(mc) :
                        MODE.equals("trailui") ? AdventureCheck.tick(mc) :
                        MODE.equals("sounds") ? CueCheck.tick(mc) :
                        MODE.equals("cold") ? ColdCheck.tick(mc) :
                        MODE.equals("controls") ? ControlsCheck.tick(mc) :
                        MODE.equals("cargo") ? PackCheck.tick(mc) :
                        MODE.equals("temper") ? ForgeCheck.tick(mc) :
                        ALIGNMENT ? EventLegacy.alignment(mc,REOPEN) :
                        EVENT_BENCH ? EventBench.tick(mc) :
                        EVENTS && Boolean.getBoolean("tas.eventSurvey") ? EventSurvey.tick(mc) :
                        EVENTS && (REOPEN || "0.40.0".equals(System.getProperty("tas.legacyRelease"))) ? EventLegacy.tick(mc,REOPEN) :
                        EVENTS ? EventView.tick(mc) :
                        PROGRESSION ? ("0.39.0".equals(System.getProperty("tas.legacyRelease"))
                        ? ProgressionSeed.tick(mc) : ProgressionCheck.tick(mc, REOPEN)) :
                        REALMS ? RealmCheck.tick(mc, REOPEN) : REALM_BOSS ? RealmBossCheck.tick(mc) :
                        SOVEREIGN ? SovereignCheck.tick(mc) :
                        HOST_ART ? HostCheck.tick(mc) : WATER_PREDATORS ? WaterPredatorCheck.tick(mc) : LAND_PREDATORS ? LandCheck.tick(mc) : LEGION_ART ? HostCheck.legion(mc) : DRAGON_RITUAL ? DragonRitualCheck.tick(mc) : VOID_NEST ? VoidNestCheck.tick(mc) : WESTERN_BOSS ? WesternCheck.tick(mc) : EAST_ART ? EastCheck.tick(mc) : DRAGON_KING ? HostCheck.dragonking(mc) : MARSHAL ? MarshalCheck.tick(mc) :
                        INFERNAL_WILD ? WildCheck.tick(mc) :
                        DELVE ? DelveCheck.tick(mc, REOPEN) : DELVE_BOSS ? DelveBossCheck.tick(mc) :
                        LURKER ? LurkerCheck.tick(mc) : DEPOSITS ? (Boolean.getBoolean("tas.ore55") ? Ore55Check.tick(mc, REOPEN) : DepositCheck.tick(mc, REOPEN)) : ISLANDS ? IslandCheck.tick(mc, REOPEN) : ABYSS ? AbyssCheck.tick(mc, REOPEN) : ABYSSHEROES ? ExpeditionHeroCheck.tick(mc) : FRAGMENT ? FragmentCheck.tick(mc) : WILDMYTHS ? WildMythCheck.tick(mc) : ARMORBENCH ? ArmorBenchCheck.tick(mc) : DEVOURER ? DevourerCheck.tick(mc) : MOUNTS ? MountCheck.tick(mc, REOPEN) : EXPEDITION ? ExpeditionCheck.tick(mc, REOPEN) : FRONTIER ? FrontierSurvey.tick(mc) : DIRECT_SLEEP ? DirectSleepCheck.tick(mc) : PASSAGES ? PassageSurvey.tick(mc) : LEGACY_RANGES ? LegacyRangesCheck.tick(mc, REOPEN) : JOURNAL ? JournalCheck.tick(mc, REOPEN) : PART_BENCH ? PartBenchCheck.tick(mc) : REGIONS ? RegionalCheck.tick(mc, REOPEN) : SOURCES ? SourceReload.tick(mc,REOPEN) : CAMP_SOAK ? CampSoak.tick(mc,REOPEN) : TOMB ? TombParity.tick(mc,REOPEN) : DENS ? DenSurvey.tick(mc,REOPEN) : BRIDGES ? BridgeSurvey.tick(mc, REOPEN) : TRAUMA ? TraumaReopen.tick(mc,REOPEN) : SMITH ? SmithCheck.tick(mc,REOPEN) : GUIDE ? GuideCheck.tick(mc,REOPEN) : BALANCE ? BalanceCheck.tick(mc,REOPEN) : RUNES ? RuneJourney.tick(mc,REOPEN) : RESCUE ? RescueCheck.tick(mc, REOPEN) : SERVICE ? FieldServiceCheck.tick(mc, REOPEN) : REPAIRS ? AnvilCheck.tick(mc,REOPEN) : STREAM ? ChunkTravel.tick(mc,REOPEN) : OASIS ? OasisSurvey.tick(mc,REOPEN) :
                        VILLAGES ? VillageSurvey.tick(mc, REOPEN) : RECORDS ? MemorialAudit.tick(mc, REOPEN) : PEEK ? PackPeekCheck.tick(mc) : GUARDIANS ? GuardianShots.tick(mc) : YEAR ? YearCheck.tick(mc) : GROWTH ? GrowthCheck.tick(mc) : SITES ? SiteSurvey.tick(mc) : TOR ? TorSurvey.tick(mc) : THORNHORN ? ThornhornSurvey.tick(mc) : AETHER ? AetherSurvey.tick(mc) : PENDANT ? PendantShots.tick(mc) :
                        WORKSHOP ? WorkshopShots.tick(mc) : MELEE ? MeleeShots.tick(mc) :
                        KIT ? KitShots.run(mc) : REVIEW ? ReviewShots.run(mc) :
                        mc.screen == null && (CULLING ? CullingCheck.tick(mc) : DRAKES ? DrakeSurvey.tick(mc) : WILD ? MythRange.tick(mc) : SCALE ? MythScaleShots.tick(mc) : HABITATS ? MythHabitat.tick(mc) : MYTHS ? MythShots.tick(mc) : ECOLOGY ? EcologyShots.tick(mc) : OPENING ? OpeningCheck.tick(mc) : EXPLORE ? ExploreCheck.tick(mc) : ORES ? OreSurvey.tick(mc) : RouteCheck.tick(mc));
            } catch (RuntimeException failure) {
                // A failed fixture must leave the integrated server through the usual disconnect path.
                mc.level.disconnect();
                mc.disconnect();
                throw failure;
            }
            if (done) {
                mc.level.disconnect();
                mc.disconnect();
                if (MODE.equals("mapbench")) MapBenchmark.disconnected();
                if (TRAUMA) TraumaReopen.checkSaved();
                System.out.println("TAS_CHECK_OK " + MODE + " clean shutdown");
                mc.stop();
            }
            return;
        }
        if (MODE.equals("audit") && task != null && task.isDone()) {
            if (!SleepCheck.tick(mc)) return;
        } else if (MODE.equals("ledger") && task != null && task.isDone()) {
            if (!LedgerCheck.tick(mc)) return;
        } else if (mc.screen != null) return;
        if (++entered < 45) return;
        if (MODE.equals("audit") && task == null && !AfterInstall.reload(mc)) return;
        if (task == null) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            task = server.submit(() -> {
                expect(WORLD_LABEL.equals(server.getWorldData().getLevelName()), "foreign save");
                var p = server.getPlayerList().getPlayer(id);
                expect(p != null && p.isAlive() && !p.isCreative(), "player not ready");
                if (KIT_SAVE) KitMigration.run(p, MODE);
                else if (ORIGINS) OriginCheck.execute(p.serverLevel());
                else if (MODE.equals("seed")) seed(p);
                else if (MODE.equals("ledger")) LedgerCheck.open(p);
                else AfterInstall.execute(p, MODE, stage);
            });
        } else if (task.isDone()) {
            task.join();
            if (MODE.equals("adopt") && stage++ == 0) {
                task = null;
                entered = 0;
                return;
            }
            mc.level.disconnect();
            mc.disconnect();
            System.out.println("TAS_CHECK_OK " + MODE + " clean shutdown");
            mc.stop();
        }
    }

    static ItemStack sword(ServerPlayer p) {
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("River Iron"));
        sword.setDamageValue(83);
        sword.enchant(p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS), 3);
        return sword;
    }

    private static void seed(ServerPlayer p) {
        var world = p.serverLevel();
        for (var pos : BlockPos.betweenClosed(BASE.offset(-5,-1,-5), BASE.offset(5,4,5))) {
            int dy = pos.getY() - BASE.getY();
            boolean side = Math.abs(pos.getX() - BASE.getX()) == 5 || Math.abs(pos.getZ() - BASE.getZ()) == 5;
            var block = dy == -1 || dy == 4 ? Blocks.STONE_BRICKS : side ? Blocks.GLASS : Blocks.AIR;
            world.setBlock(pos, block.defaultBlockState(), 2);
        }
        p.setRespawnPosition(Level.OVERWORLD, BASE, 0, true, false);
        p.teleportTo(BASE.getX()+0.5, BASE.getY(), BASE.getZ()+0.5);
        world.setBlockAndUpdate(BASE.west(2), Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity)world.getBlockEntity(BASE.west(2));
        chest.setItem(0, sword(p));
        chest.setItem(6, new ItemStack(Items.ELYTRA));
        chest.setItem(19, new ItemStack(Items.COPPER_INGOT, 43));
        chest.setChanged();
        var skeleton = EntityType.SKELETON.create(world);
        skeleton.setNoAi(true);
        skeleton.setPersistenceRequired();
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        skeleton.setPos(BASE.east(3).getBottomCenter());
        expect(world.addFreshEntity(skeleton), "skeleton setup");
        var trader = EntityType.VILLAGER.create(world);
        trader.setVillagerData(trader.getVillagerData().setProfession(VillagerProfession.WEAPONSMITH));
        trader.setNoAi(true);
        trader.setPersistenceRequired();
        trader.getOffers().clear();
        trader.getOffers().add(new MerchantOffer(new ItemCost(Items.EMERALD, 7), sword(p), 6, 1, .05f));
        trader.setPos(BASE.south(3).getBottomCenter());
        expect(world.addFreshEntity(trader), "trader setup");
        LegacySnapshot.record(p, chest, skeleton, trader);
        System.out.println("TAS_CHECK_SEEDED house chest legacy_sword elytra skeleton trader");
    }

    private static boolean galleryFrame(Minecraft mc) {
        try {
            return (boolean)Class.forName("dev.theancientsouls.gallery.Gallery55").getMethod("tick",Minecraft.class).invoke(null,mc);
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }
}
