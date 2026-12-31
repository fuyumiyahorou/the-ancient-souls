#requires -Version 7.0
# Package an already built and tested release. This script does not run Gradle.
param([switch]$VerifyJarOnly,[switch]$ModelsOnly,[switch]$GameplayOnly)
if ($ModelsOnly -and $GameplayOnly) { throw 'Choose either model or gameplay packaging' }
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    $properties = ConvertFrom-StringData -StringData ((Get-Content gradle.properties -Encoding utf8 |
        Where-Object { $_ -match '^mod_version=' }) -join "\n")
    $version = $properties.mod_version
    if (!$ModelsOnly -and $version -in '0.47.0','0.47.1','0.48.0','0.49.0','0.50.0','0.51.0','0.52.0','0.53.0','0.53.1','0.54.0','0.54.1','0.54.2','0.54.3','0.54.4','0.54.5','0.54.6','0.55.0','0.55.1','0.55.2') { $GameplayOnly = $true }
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Missing release version' }
    $jar = Get-Item "build/libs/the_ancient_souls-$version.jar"
    $archive = [System.IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
      $names = $archive.Entries.FullName
      foreach ($entry in @('META-INF/neoforge.mods.toml','dev/theancientsouls/TheAncientSouls.class','data/the_ancient_souls/worldgen/world_preset/great_ranges.json','data/the_ancient_souls/enchantment/regulation.json','dev/theancientsouls/world/GreatRangesGenerator.class','dev/theancientsouls/enchant/LedgerScreen.class','dev/theancientsouls/landmarks/Landmarks.class','dev/theancientsouls/ecology/RockBeast.class','the_ancient_souls.gear.mixins.json','the_ancient_souls.enchant.mixins.json','the_ancient_souls.souls.mixins.json','gear_recipes/pack.mcmeta','gear_recipes/data/minecraft/recipe/iron_sword.json','assets/the_ancient_souls/lang/zh_cn.json','data/the_ancient_souls/worldgen/configured_feature/snow_tomb.json')) { if ($entry -notin $names) { throw "Missing $entry" } }
      $hudIcons = @($names | Where-Object { $_ -match '^assets/the_ancient_souls/textures/gui/sprites/hud/icons/[a-z_]+\.png$' })
      if ($hudIcons.Count -ne 52) { throw "Expected 52 HUD icons, found $($hudIcons.Count)" }
      foreach ($entry in 'dev/theancientsouls/clientmap/ParchmentScreen.class','dev/theancientsouls/clientmap/MapSurvey.class',
            'dev/theancientsouls/clientmap/SurveyRaster.class','dev/theancientsouls/clientmap/SurveyTerrain.class',
            'dev/theancientsouls/cartography/MapMarkers.class','dev/theancientsouls/core/MapIdentity.class',
            'dev/theancientsouls/adventure/ChallengeHud.class','dev/theancientsouls/adventure/AdventureSync.class',
            'dev/theancientsouls/adventure/EventStatusScreen.class','dev/theancientsouls/combat/BattleSync.class',
            'dev/theancientsouls/combat/BattleHud.class','dev/theancientsouls/clienthud/HudEditor.class',
            'dev/theancientsouls/clienthud/HudLayout.class','dev/theancientsouls/clienthud/HudIcons.class',
            'dev/theancientsouls/clienthud/ClientKeys.class','dev/theancientsouls/clienthud/HudConfig.class',
            'dev/theancientsouls/combat/CombatFeedback.class','dev/theancientsouls/materials/AssemblyMenu.class',
            'dev/theancientsouls/mixin/SurfaceHuntMixin.class','dev/theancientsouls/events/SurfaceHunt.class',
            'dev/theancientsouls/equipment/HoningProgress.class','dev/theancientsouls/guide/Milestone.class',
            'dev/theancientsouls/travel/WaystoneMenu.class','dev/theancientsouls/events/EventKind.class','dev/theancientsouls/events/EventRules.class',
            'dev/theancientsouls/events/EventData.class','dev/theancientsouls/events/WorldEvents.class',
            'dev/theancientsouls/events/EventEncounters.class','dev/theancientsouls/events/EventBounty.class',
            'dev/theancientsouls/equipment/EquippedRunes.class','dev/theancientsouls/clienthud/EventNotice.class',
            'dev/theancientsouls/potential/PotentialRules.class','dev/theancientsouls/mixin/EventWalkerMixin.class',
            'dev/theancientsouls/mixin/EventArrowMixin.class',
            'dev/theancientsouls/equipment/ArmorSets.class','dev/theancientsouls/enchant/RuneTiers.class',
            'dev/theancientsouls/clienthud/PressureScreen.class','dev/theancientsouls/expedition/PressureView.class',
            'dev/theancientsouls/enchant/RuneAtlas.class','dev/theancientsouls/enchant/RuneAtlasSync.class',
            'dev/theancientsouls/clienthud/GuideSteps.class','dev/theancientsouls/equipment/GearTooltip.class',
            'dev/theancientsouls/potential/AllocationRequest.class','dev/theancientsouls/potential/Potential.class',
            'assets/the_ancient_souls/models/item/potential_crystal.json','assets/the_ancient_souls/textures/item/kit/potential_crystal.png',
            'dev/theancientsouls/realms/RealmStructure.class','dev/theancientsouls/realms/RealmPiece.class',
            'dev/theancientsouls/realms/RealmLayout.class','dev/theancientsouls/realms/RealmRunes.class',
            'dev/theancientsouls/realms/RealmArts.class','dev/theancientsouls/realms/RealmWings.class',
            'dev/theancientsouls/realms/RealmGear.class','dev/theancientsouls/realms/RealmGearAnchor.class',
            'dev/theancientsouls/ecology/RealmBossRenderer.class',
            'data/the_ancient_souls/worldgen/structure/tide_sanctum.json',
            'data/the_ancient_souls/worldgen/structure_set/tide_sanctum.json',
            'data/the_ancient_souls/worldgen/structure/ember_citadel.json',
            'data/the_ancient_souls/worldgen/structure_set/ember_citadel.json',
            'data/the_ancient_souls/worldgen/structure/astral_court.json',
            'data/the_ancient_souls/worldgen/structure_set/astral_court.json',
            'data/the_ancient_souls/enchantment/brine_echo.json',
            'data/the_ancient_souls/enchantment/quench_edge.json',
            'data/the_ancient_souls/enchantment/rift_sight.json',
            'data/the_ancient_souls/recipe/accessories/veil_anchor.json',
            'data/the_ancient_souls/recipe/equipment/brand_long_shaft.json',
            'data/the_ancient_souls/recipe/equipment/current_lining.json',
            'dev/theancientsouls/delve/DelveStructure.class','dev/theancientsouls/delve/DelvePiece.class',
            'dev/theancientsouls/delve/DelveLayout.class','dev/theancientsouls/delve/DelveBoss.class',
            'dev/theancientsouls/delve/BossArts.class','dev/theancientsouls/delve/DelveWings.class',
            'dev/theancientsouls/delve/DelveBattle.class','dev/theancientsouls/delve/DelveGear.class',
            'dev/theancientsouls/mixin/DelveLocateMixin.class',
            'data/the_ancient_souls/worldgen/structure/ancient_delve.json',
            'data/the_ancient_souls/worldgen/structure_set/ancient_delve.json',
            'data/the_ancient_souls/recipe/accessories/folded_star_charm.json',
            'data/the_ancient_souls/recipe/equipment/censer_short_grip.json',
            'data/the_ancient_souls/recipe/equipment/bastion_lining.json',
            'dev/theancientsouls/expedition/WorldPressure.class','dev/theancientsouls/expedition/TrialSpire.class',
            'dev/theancientsouls/expedition/ExpeditionOres.class','dev/theancientsouls/expedition/ExpeditionCharms.class',
            'dev/theancientsouls/expedition/RimeShaft.class','dev/theancientsouls/ecology/RimeLurker.class',
            'dev/theancientsouls/ecology/RimeLurkerRenderer.class','dev/theancientsouls/mixin/HostileProjectileMixin.class',
            'data/the_ancient_souls/recipe/accessories/spire_charm.json','data/the_ancient_souls/recipe/equipment/rime_long_shaft.json',
            'data/the_ancient_souls/loot_table/blocks/rime_ore.json','data/the_ancient_souls/loot_table/blocks/pyre_ore.json',
            'data/the_ancient_souls/loot_table/blocks/chime_ore.json','assets/the_ancient_souls/textures/block/expedition/spire_seal.png',
            'dev/theancientsouls/world/RegionalBiomeSource.class','dev/theancientsouls/materials/PartBench.class',
            'dev/theancientsouls/mixin/ArmorAbilityMixin.class','dev/theancientsouls/mixin/PowderBootsMixin.class',
            'dev/theancientsouls/mixin/MobMeleeWearMixin.class','data/minecraft/tags/item/freeze_immune_wearables.json',
            'data/the_ancient_souls/worldgen/biome/frostwood.json','data/the_ancient_souls/worldgen/biome/ember_crags.json',
            'data/the_ancient_souls/worldgen/biome/luminous_heights.json',
            'dev/theancientsouls/materials/FireDrillItem.class','dev/theancientsouls/survival/LoadedTerrain.class',
            'dev/theancientsouls/ecology/MythAge.class','dev/theancientsouls/ecology/AdultDrakeRenderer.class',
            'dev/theancientsouls/ecology/AdultMistkirinRenderer.class','dev/theancientsouls/ecology/AdultTidecoilRenderer.class',
            'dev/theancientsouls/landmarks/Dungeon.class','dev/theancientsouls/bosses/GuardianCombat.class',
            'dev/theancientsouls/bosses/GuardianRoster.class','dev/theancientsouls/bosses/GuardianIdentity.class',
            'dev/theancientsouls/trauma/Care.class','dev/theancientsouls/trauma/CareRequest.class',
            'dev/theancientsouls/equipment/LocalArmor.class','dev/theancientsouls/equipment/LocalArmorTooltip.class',
            'dev/theancientsouls/equipment/AnvilRepairs.class','dev/theancientsouls/equipment/RepairSelection.class',
            'dev/theancientsouls/equipment/FieldRepair.class','dev/theancientsouls/equipment/RepairOverlay.class',
            'dev/theancientsouls/mixin/AnvilMenuMixin.class','dev/theancientsouls/enchant/mixin/AnvilScreenMixin.class',
            'dev/theancientsouls/enchant/BookPlan.class','dev/theancientsouls/enchant/BookOverlay.class',
            'dev/theancientsouls/workshop/Workshop.class','dev/theancientsouls/workshop/WorkshopCodec.class',
            'dev/theancientsouls/workshop/WorkshopRules.class','dev/theancientsouls/clienthud/WorkshopScreen.class',
            'dev/theancientsouls/equipment/PartGrades.class','dev/theancientsouls/souls/SkillCeilings.class',
            'data/the_ancient_souls/workshop/defaults.json',
            'data/the_ancient_souls/elites/defaults.json','dev/theancientsouls/ecology/EliteConfig.class',
            'dev/theancientsouls/ecology/EliteRules.class','dev/theancientsouls/mixin/FoodOnAStickMixin.class',
            'gear_recipes/data/minecraft/recipe/carrot_on_a_stick.json','gear_recipes/data/minecraft/recipe/warped_fungus_on_a_stick.json',
            'dev/theancientsouls/guide/Milestone.class','dev/theancientsouls/guide/GuideDiscovery.class',
            'dev/theancientsouls/clienthud/GuideScreen.class','dev/theancientsouls/clienthud/GuideBook.class',
            'dev/theancientsouls/clienthud/GuideRecipes.class',
            'dev/theancientsouls/balance/Rules.class','dev/theancientsouls/balance/RuleCodec.class',
            'dev/theancientsouls/balance/Balance.class','dev/theancientsouls/clienthud/BalanceScreen.class',
            'data/the_ancient_souls/balance/defaults.json',
            'dev/theancientsouls/world/Oasis.class','dev/theancientsouls/world/OasisPlot.class','dev/theancientsouls/world/OasisBank.class',
            'dev/theancientsouls/survival/ThermalExposure.class','dev/theancientsouls/mixin/ChunkUnloadMixin.class',
            'data/the_ancient_souls/worldgen/configured_feature/oasis.json','data/the_ancient_souls/worldgen/placed_feature/oasis.json',
            'data/the_ancient_souls/neoforge/biome_modifier/oasis.json','data/the_ancient_souls/tags/worldgen/biome/oasis.json',
            'dev/theancientsouls/travel/VillageWaystones.class','dev/theancientsouls/travel/VillagePost.class',
            'dev/theancientsouls/travel/VillagePlot.class','dev/theancientsouls/remains/MemorialPage.class','dev/theancientsouls/remains/Memorials.class',
            'dev/theancientsouls/remains/MemorialScreen.class','dev/theancientsouls/remains/RemainsScreen.class',
            'dev/theancientsouls/ecology/GuardianAdornment.class','dev/theancientsouls/ecology/IskarRenderer.class',
            'dev/theancientsouls/ecology/VolkarRenderer.class','dev/theancientsouls/ecology/CelosRenderer.class',
          'dev/theancientsouls/accessories/AccessoriesScreen.class','dev/theancientsouls/world/AetherCavern.class',
          'dev/theancientsouls/ecology/Veinborer.class','dev/theancientsouls/ecology/GnarledTreant.class',
          'dev/theancientsouls/landmarks/WayfarerRuin.class','dev/theancientsouls/landmarks/WayfarerCache.class',
          'dev/theancientsouls/landmarks/WayfarerLayout.class','dev/theancientsouls/travel/WaystoneSite.class',
          'dev/theancientsouls/exploration/SiteMaps.class','dev/theancientsouls/exploration/SiteDirectory.class',
          'dev/theancientsouls/souls/SkillEffects.class','dev/theancientsouls/souls/SkillPreview.class',
          'dev/theancientsouls/souls/Angling.class','dev/theancientsouls/mixin/FishingWaitMixin.class',
          'dev/theancientsouls/mixin/FishingHookWaitMixin.class',
          'dev/theancientsouls/clienthud/AlmanacScreen.class','dev/theancientsouls/food/CampKitchen.class',
          'dev/theancientsouls/food/BerryHarvest.class','dev/theancientsouls/food/GourdHarvest.class',
          'dev/theancientsouls/mixin/BerryHarvestMixin.class','dev/theancientsouls/mixin/GourdStemMixin.class',
          'data/the_ancient_souls/recipe/food/pumpkin_soup.json','data/the_ancient_souls/advancement/recipes/food/pumpkin_soup.json',
          'assets/the_ancient_souls/models/item/pumpkin_soup.json','assets/the_ancient_souls/textures/item/materials/pumpkin_soup.png',
          'dev/theancientsouls/ecology/Grainweaver.class','dev/theancientsouls/ecology/Cairnguard.class',
          'dev/theancientsouls/ecology/Siltjaw.class','dev/theancientsouls/ecology/SiltjawRenderer.class',
          'dev/theancientsouls/materials/AssemblyPlan.class','dev/theancientsouls/materials/AssemblyMenu.class',
          'dev/theancientsouls/combat/CombatClient.class','dev/theancientsouls/combat/MeleePose.class',
          'dev/theancientsouls/mixin/PlayerMeleePoseMixin.class','dev/theancientsouls/mixin/PlayerMeleeGripMixin.class',
          'dev/theancientsouls/ecology/RedcragDrake.class','dev/theancientsouls/ecology/RedcragDrakeRenderer.class',
          'dev/theancientsouls/landmarks/DrakeDen.class','dev/theancientsouls/landmarks/DenLayout.class',
          'assets/the_ancient_souls/models/item/redcrag_scale.json','assets/the_ancient_souls/textures/item/kit/redcrag_scale.png',
          'dev/theancientsouls/ecology/MobCuboid.class','dev/theancientsouls/ecology/CopperTor.class',
          'dev/theancientsouls/materials/AnimalHarvest.class',
          'data/the_ancient_souls/loot_table/entities/siltjaw.json','data/minecraft/tags/entity_type/can_breathe_under_water.json',
          'dev/theancientsouls/landmarks/DungeonSpacing.class','dev/theancientsouls/survival/Hazard.class',
          'data/the_ancient_souls/damage_type/parasites.json','data/the_ancient_souls/damage_type/hypothermia.json',
          'data/the_ancient_souls/damage_type/heatstroke.json','data/the_ancient_souls/damage_type/dehydration.json',
          'dev/theancientsouls/ecology/RockDen.class','dev/theancientsouls/landmarks/TombWatch.class',
          'dev/theancientsouls/world/RainBands.class','data/minecraft/tags/entity_type/arthropod.json',
          'data/minecraft/tags/entity_type/skeletons.json','data/the_ancient_souls/loot_table/entities/veinborer.json',
          'dev/theancientsouls/accessories/BackpackScreen.class','dev/theancientsouls/accessories/StorageScreen.class',
          'assets/the_ancient_souls/models/item/wooden_sword_guard.json','data/the_ancient_souls/recipe/equipment/wooden_sword_blade.json',
          'dev/theancientsouls/mixin/HealthHudMixin.class','dev/theancientsouls/equipment/EquipmentTemplate.class',
          'dev/theancientsouls/compat/AssemblyJei.class','dev/theancientsouls/combat/Stroke.class',
          'data/the_ancient_souls/worldgen/placed_feature/surface_forage.json','data/the_ancient_souls/recipe/copper_from_shell.json',
          'dev/theancientsouls/remains/ExchangeLog.class','dev/theancientsouls/clienthud/StatusScreen.class',
          'dev/theancientsouls/enchant/RuneScreen.class','dev/theancientsouls/materials/AssemblyScreen.class',
          'dev/theancientsouls/travel/WaystoneScreen.class','dev/theancientsouls/remains/GraveRenderer.class',
          'dev/theancientsouls/remains/RemainsScreen.class',
          'dev/theancientsouls/exploration/ResourceMaps.class','data/the_ancient_souls/loot_modifiers/resource_maps.json') {
          if ($entry -notin $names) { throw "Missing $entry" }
      }
      foreach ($entry in 'data/the_ancient_souls/dimension/abyss.json',
          'data/the_ancient_souls/dimension_type/abyss.json',
          'dev/theancientsouls/abyss/gate/AbyssGates.class',
          'dev/theancientsouls/abyss/heroes/ExpeditionHeroes.class',
          'dev/theancientsouls/abyss/fragment/SoulFragment.class',
          'dev/theancientsouls/food/harvest/HarvestTable.class',
          'dev/theancientsouls/adventure/cache/AdvancedAnnex.class') {
          if ($entry -cnotin $names) { throw "Missing expedition entry $entry" }
      }
      $sprites = @($names | Where-Object { $_ -match '^assets/the_ancient_souls/textures/item/gear/.+\.png$' })
      foreach ($species in 'Mosslight','Cragplume','Cinderback','Chimeskate','Siltjaw','Thornhorn') {
          $id = $species.ToLowerInvariant()
          foreach ($entry in "dev/theancientsouls/ecology/$species.class",
              "dev/theancientsouls/ecology/${species}Renderer.class",
              "data/the_ancient_souls/neoforge/biome_modifier/$id.json",
              "data/the_ancient_souls/loot_table/entities/$id.json") {
              if ($entry -notin $names) { throw "Missing species resource $entry" }
          }
      }
      if ($sprites.Count -ne 140) { throw "Incomplete weapon art: $($sprites.Count)" }
      if (@($names | Where-Object { $_ -like 'assets/minecraft/textures/gui/sprites/hud/heart/*' }).Count) {
          throw 'Use the active vanilla heart atlas, without shipping texture overrides'
      }
      $kitRoot = (Resolve-Path -LiteralPath 'build/generated/kitArt').Path
      $kitEntries = @(Get-ChildItem -LiteralPath $kitRoot -Recurse -File | ForEach-Object {
          [IO.Path]::GetRelativePath($kitRoot,$_.FullName).Replace('\','/')
      })
      # Four hand-painted deposits now live with the other ores in src/main/resources.
      # Each of the 48 generated armour pieces has a separate heavy model and item texture.
      $heavy = if ([version]$version -ge [version]'0.52.0') {48} else {0}
      if ($kitEntries.Count -ne (467+2*$heavy) -or ($kitEntries -like '*/models/item/*.json').Count -ne (218+$heavy) -or
          ($kitEntries -like '*/textures/item/kit/*.png').Count -ne (218+$heavy) -or
          ($kitEntries -like '*/textures/models/armor/*.png').Count -ne 28 -or
          ($kitEntries -like '*/textures/block/*.png').Count -ne 3) { throw 'Incomplete armor or projectile artwork' }
      $recipes = @(foreach ($metal in 'rock_shell','copper','bronze','steel','violet_steel','dark_steel','white_gold','red_gold','violet_gold','dark_gold','royal','regal') {
          foreach ($slot in 'boots','leggings','chestplate','helmet') { "$($metal)_$slot" }
      })
      foreach ($metal in 'steel','frost_iron','ember_steel','violet_steel','dark_steel','white_gold','red_gold','violet_gold','dark_gold') { $recipes += "$($metal)_bow","$($metal)_crossbow" }
      foreach ($id in $recipes) {
          foreach ($part in 'core','fitted') {
              $asset = "assets/the_ancient_souls/models/item/$($part)_$id.json"
              if ($asset -cnotin $kitEntries) { throw "Missing $asset" }
          }
      }
      $data = @($recipes | ForEach-Object { "data/the_ancient_souls/recipe/fittings/$_.json" })
      $data += 'the_ancient_souls.climate.mixins.json','gear_recipes/data/minecraft/recipe/flint_and_steel.json',
          'dev/theancientsouls/equipment/WeaponGrip.class','dev/theancientsouls/equipment/FireStriker.class',
          'dev/theancientsouls/trauma/FieldMedicine.class','dev/theancientsouls/primitive/PrimitiveCraft.class',
          'dev/theancientsouls/landmarks/FrontierRuin.class','dev/theancientsouls/world/WildPassage.class'
      foreach ($item in 'hearth_ring','breeze_ring','stride_ring','antidote_ring','pain_patch','base_waystone') {
          $part = if ($item.EndsWith('_ring')) { "accessories/$item" } else { $item }
          $data += "data/the_ancient_souls/recipe/$part.json","assets/the_ancient_souls/models/item/$item.json"
      }
      $data += 'data/the_ancient_souls/events/defaults.json','data/the_ancient_souls/potential/defaults.json'
      $data += 'data/minecraft/tags/item/enchantable/armor.json','data/the_ancient_souls/workshop/defaults.json','data/the_ancient_souls/recipe/potential_crystal.json'
      foreach ($family in 'sharpness','power','efficiency','protection','unbreaking') {
          $data += "data/the_ancient_souls/recipe/pinnacle_$family.json"
          foreach ($tier in 'advanced','pinnacle') {
              $data += "data/the_ancient_souls/enchantment/$($tier)_$family.json"
          }
      }
      foreach ($feature in 'sunken_city','sky_crossing','wild_passage') {
          foreach ($folder in 'neoforge/biome_modifier','worldgen/configured_feature','worldgen/placed_feature') {
              $name = if ($folder -eq 'neoforge/biome_modifier' -and $feature -ne 'wild_passage') { "add_$feature" } else { $feature }
              $data += "data/the_ancient_souls/$folder/$name.json"
          }
      }
      $data += 'data/minecraft/tags/item/trimmable_armor.json','the_ancient_souls.gear.mixins.json'
      $data += 'data/the_ancient_souls/loot_table/entities/redcrag_drake.json'
      $data += 'assets/the_ancient_souls/blockstates/aether_ore.json','assets/the_ancient_souls/models/block/aether_ore.json',
          'assets/the_ancient_souls/models/item/aether_ore.json','assets/the_ancient_souls/textures/block/aether_ore.png',
          'assets/the_ancient_souls/models/item/aether_amulet.json','assets/the_ancient_souls/models/item/aether_crystal.json',
          'data/the_ancient_souls/loot_table/blocks/aether_ore.json','data/the_ancient_souls/neoforge/biome_modifier/aether_cavern.json',
          'data/the_ancient_souls/worldgen/configured_feature/aether_cavern.json','data/the_ancient_souls/worldgen/placed_feature/aether_cavern.json',
          'data/the_ancient_souls/advancement/recipes/accessories/aether_amulet.json'
      $data += 'data/the_ancient_souls/recipe/hard_horn_from_goat_horn.json',
          'data/the_ancient_souls/advancement/recipes/materials/hard_horn_from_goat_horn.json',
          'data/the_ancient_souls/tags/entity_type/thornhorn_predators.json',
          'data/the_ancient_souls/neoforge/biome_modifier/thornhorn.json',
          'data/the_ancient_souls/loot_table/entities/thornhorn.json',
          'data/the_ancient_souls/worldgen/configured_feature/wayfarer_ruin.json',
          'data/the_ancient_souls/worldgen/placed_feature/wayfarer_ruin.json',
          'data/the_ancient_souls/neoforge/biome_modifier/wayfarer_ruin.json',
          'data/the_ancient_souls/loot_table/chests/wayfarer_ruin_cold.json',
          'data/the_ancient_souls/loot_table/chests/wayfarer_ruin_hot.json',
          'data/the_ancient_souls/loot_table/chests/wayfarer_ruin_temperate.json',
          'data/the_ancient_souls/neoforge/biome_modifier/copper_tor.json',
          'data/the_ancient_souls/worldgen/configured_feature/copper_tor.json',
          'data/the_ancient_souls/worldgen/placed_feature/copper_tor.json',
          'assets/the_ancient_souls/models/item/hard_horn.json','assets/the_ancient_souls/models/item/sinew.json',
          'assets/the_ancient_souls/textures/item/materials/hard_horn.png','assets/the_ancient_souls/textures/item/materials/sinew.png'
      foreach ($accessory in 'aether_amulet','wind_amulet') {
          $data += "data/the_ancient_souls/recipe/accessories/$accessory.json"
      }
      foreach ($accessory in 'travel_pack','frame_pack','pouch_belt') {
          $data += "assets/the_ancient_souls/models/item/$accessory.json"
          if ("data/the_ancient_souls/recipe/accessories/$accessory.json" -in $names) {
              throw "Unexpected crafting-table recipe for $accessory"
          }
      }
      foreach ($ore in 'ancient_vein','astral_ore','inferno_ore','skyheart_ore') {
          $data += "assets/the_ancient_souls/textures/block/deposits/$ore.png"
      }
      if ([version]$version -ge [version]'0.54.0') {
          $data += 'dev/theancientsouls/clienthud/VitalIsland.class','dev/theancientsouls/clienthud/VitalSnapshot.class',
              'dev/theancientsouls/clienthud/Heartbeat.class','dev/theancientsouls/mixin/IslandEffectsMixin.class',
              'dev/theancientsouls/clienthud/DefenseDetailsScreen.class'
      }
      if ([version]$version -ge [version]'0.53.1') {
          foreach ($animal in 'sunmane','reedstinger','snarebloom','cockatrice','wyvern','void_dragon') {
              $data += "data/the_ancient_souls/loot_table/entities/$animal.json"
          }
          foreach ($raw in 'game_meat','stinger_tail','snare_bud','drake_meat','bug_meat','reptile_meat','wild_fowl','ray_fillet') {
              foreach ($fire in 'smelting','smoking','campfire_cooking') {
                  $data += "data/the_ancient_souls/recipe/harvest/cooked_${raw}_$fire.json"
              }
          }
          foreach ($meal in 'tail_skewer','game_stew','bud_toast','reptile_skewer','reptile_stew','fowl_sandwich','fowl_pie',
                  'ray_soup','ray_wrap','drake_steak','drake_hotpot','bug_cracker','bug_salad') {
              $data += "data/the_ancient_souls/recipe/harvest/$meal.json"
          }
      }
      if ([version]$version -ge [version]'0.52.0') {
          $data += 'dev/theancientsouls/clienthud/JournalScreen.class','dev/theancientsouls/clienthud/HudWarnings.class',
              'dev/theancientsouls/clienthud/KeyCaps.class','dev/theancientsouls/mixin/KeyCapsMixin.class',
              'dev/theancientsouls/mixin/AbyssMapDataMixin.class','dev/theancientsouls/materials/GearReadout.class',
              'data/the_ancient_souls/advancement/recipes/discovery/plant_fiber.json',
              'assets/minecraft/font/default.json','assets/the_ancient_souls/textures/font/keycaps.png'
      }
      if ([version]$version -ge [version]'0.51.0') {
          $data += 'dev/theancientsouls/world/TrailCave.class','dev/theancientsouls/world/CaveListening.class',
              'dev/theancientsouls/world/CaveListeningSurvey.class','dev/theancientsouls/survival/NightPressure.class',
              'dev/theancientsouls/ecology/ShallowMining.class','dev/theancientsouls/ecology/land/LandPredators$DaylightChoice.class'
      }
      if ([version]$version -ge [version]'0.50.0') {
          $data += 'dev/theancientsouls/combat/javelin/FieldJavelin.class','dev/theancientsouls/combat/javelin/JavelinProjectile.class',
              'dev/theancientsouls/combat/javelin/JavelinRenderer.class','dev/theancientsouls/landmarks/WayfarerStop.class',
              'dev/theancientsouls/travel/orders/VillageOrders.class','dev/theancientsouls/clienthud/OpeningRoutesScreen.class',
              'dev/theancientsouls/guide/OpeningRoute.class','dev/theancientsouls/survival/RainFill.class','dev/theancientsouls/survival/CampSurvey.class',
              'data/the_ancient_souls/recipe/field_javelin.json','assets/the_ancient_souls/models/item/field_javelin.json'
          foreach ($kind in 'camp','dig','bark') { $data += "data/the_ancient_souls/loot_table/chests/wayfarer_stop_$kind.json" }
      }
      if ([version]$version -ge [version]'0.49.0') {
          $data += 'dev/theancientsouls/accessories/BeltUse$Swap.class','dev/theancientsouls/souls/SoulClient$Skills.class',
              'dev/theancientsouls/ecology/land/LandPredators.class','data/minecraft/tags/damage_type/no_knockback.json'
      }
      if ([version]$version -ge [version]'0.48.0') {
          $data += 'dev/theancientsouls/accessories/AccessoriesMenu$PocketSlot.class',
              'dev/theancientsouls/inventoryops/InventoryToolbar.class','dev/theancientsouls/inventoryops/SweepPath.class',
              'dev/theancientsouls/mixin/ChatMargin.class'
      }
      $data += 'dev/theancientsouls/accessories/BeltWheel.class','dev/theancientsouls/inventoryops/InventoryOps.class',
          'dev/theancientsouls/clienthud/HeadingHud.class','dev/theancientsouls/trauma/BandageCharge.class',
          'dev/theancientsouls/souls/ExperienceSouls.class','dev/theancientsouls/combat/ShieldGuard.class'
      foreach ($layer in 'deep','surface') {
          foreach ($folder in 'neoforge/biome_modifier','worldgen/configured_feature','worldgen/placed_feature') {
              $data += "data/the_ancient_souls/$folder/drake_$layer.json"
          }
      }
      if ([version]$version -ge [version]'0.55.2') {
          $data += 'dev/theancientsouls/materials/DrakeCatalysts.class','dev/theancientsouls/food/MobFoodDrops.class',
              'data/the_ancient_souls/recipe/frost_iron_blend.json'
          foreach ($id in 'flame_gland','frost_marrow','storm_sac','umbral_marrow','frost_flux','frost_iron_blend') {
              $data += "assets/the_ancient_souls/textures/item/materials/$id.png","assets/the_ancient_souls/models/item/$id.json"
          }
      }
      foreach ($entry in $kitEntries + $data + @('dev/theancientsouls/equipment/KitArmor.class',
          'dev/theancientsouls/traits/RangedTraits.class','dev/theancientsouls/mixin/SkeletonPoseMixin.class',
          'dev/theancientsouls/mixin/RangedHandMixin.class')) {
          if ($entry -cnotin $names) { throw "Missing equipment entry $entry" }
      }
      Write-Output "Verified $($kitEntries.Count) equipment assets, $($recipes.Count) fitting recipes"
      $art = Import-Csv -LiteralPath docs/item-art.csv
      $images = @($names | Where-Object { $_ -match '^assets/the_ancient_souls/textures/item/(?!kit/).+\.png$' })
      $expectedSprites = if ([version]$version -ge [version]'0.55.2') {739} elseif ([version]$version -ge [version]'0.54.6') {733} elseif ([version]$version -ge [version]'0.53.1') {731} elseif ([version]$version -ge [version]'0.53.0') {708} elseif ([version]$version -ge [version]'0.52.0') {684} else {591}
      if ($art.Count -ne $expectedSprites -or $images.Count -ne $art.Count -or ($art.texture | Sort-Object -Unique).Count -ne $expectedSprites) { throw 'Invalid sprite manifest or item texture count' }
      foreach ($row in $art) {
          $asset = "assets/the_ancient_souls/textures/item/$($row.texture).png"
          if ($asset -notin $images -or [int]$row.overflow_pixels -ne 0) { throw "Invalid item art $asset" }
      }
      $fauna = 'assets/the_ancient_souls/textures/block/fauna/'
      $artFiles = @(Get-ChildItem -LiteralPath 'art/mobs' -File -Filter '*.pixels')
      $expectedTiles = @(foreach ($sheet in $artFiles) {
          $drawings = Select-String -LiteralPath $sheet.FullName -Pattern '^\s*\[([a-z0-9_]+)\]\s*$' -Encoding utf8
          foreach ($part in $drawings) { "$fauna$($sheet.BaseName)/$($part.Matches[0].Groups[1].Value).png" }
      })
      $renderedTiles = @($names | Where-Object { $_.StartsWith($fauna) -and $_.EndsWith('.png') })
      $renderers = Get-ChildItem -LiteralPath 'src/main/java/dev/theancientsouls/ecology' -File -Filter '*Renderer.java'
      $code = (Get-Content -LiteralPath $renderers.FullName -Encoding utf8) -join [Environment]::NewLine
      $refs = @([regex]::Matches($code, '"([a-z0-9_]+/[a-z0-9_]+)"') |
          ForEach-Object { "$fauna$($_.Groups[1].Value).png" } | Sort-Object -Unique)
      # Shared skeletons select their sheet at runtime. Expand their actual Java constructors and tile calls.
      foreach ($model in 'ElementalDrakeRenderer','WildMythRenderer','DevourerRenderer') {
          $source = Get-Content -Raw -Encoding utf8 -LiteralPath "src/main/java/dev/theancientsouls/ecology/$model.java"
          if ($model -eq 'DevourerRenderer') {
              if (!$source.Contains('"astral_devourer/"+name+"_"')) { throw 'Unexpected plate atlas' }
              $roots = [regex]::Matches($source,'plates\("([a-z_]+)"\)') | ForEach-Object { 'astral_devourer/' + $_.Groups[1].Value + '_' }
              $suffix = 'stem\+"([a-z_]+)"'
          } else {
              $roots = [regex]::Matches($source,'new (?:Hide|Skin)\("([a-z_]+)"\)') | ForEach-Object { $_.Groups[1].Value + '/' }
              $suffix = '(?:\broot\+|\bs\+|\btile\()"([a-z_]+)"'
          }
          $parts = [regex]::Matches($source,$suffix) | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
          if (!$roots -or !$parts) { throw "No dynamic art references for $model" }
          foreach ($prefix in $roots) {
              foreach ($part in $parts) { $refs += "$fauna$prefix$part.png" }
          }
      }
      $refs = @($refs | Sort-Object -Unique)
      if ($artFiles.Count -lt 16 -or (Compare-Object $expectedTiles $renderedTiles -CaseSensitive) -or
          (Compare-Object $expectedTiles $refs -CaseSensitive)) {
          throw 'Mob texture references, pixel sources and jar contents must match'
      }
      Write-Output "Verified $($renderedTiles.Count) mob textures on $($artFiles.Count) sheets"
      foreach ($required in 'data/the_ancient_souls/bestiary/vanilla.tsv','data/the_ancient_souls/bestiary/factions.tsv','data/the_ancient_souls/bestiary/souls.tsv','dev/theancientsouls/bestiary/BestiaryLedger.class','dev/theancientsouls/bestiary/BestiarySync.class','dev/theancientsouls/clienthud/BestiaryScreen.class') {
          if ($required -cnotin $names) { throw "Missing $required" }
      }
      # Reject stale copies if artwork or menus changed since the last build.
      foreach ($entry in $archive.Entries) {
          if ($entry.Name -eq '') { continue }
          if ($entry.FullName.StartsWith($fauna)) {
              $src = Join-Path build/generated/mobArt $entry.FullName
          } elseif ($entry.FullName -cin $kitEntries) {
              $src = Join-Path $kitRoot $entry.FullName
          } elseif ($entry.FullName -like 'dev/theancientsouls/*.class') {
              $src = Join-Path build/classes/java/main $entry.FullName
          } elseif ($entry.FullName -cin $data -or $entry.FullName.StartsWith("data/the_ancient_souls/bestiary/") -or $entry.FullName -match '^assets/the_ancient_souls/(textures/item|models/item|lang)/') {
              $src = Join-Path src/main/resources $entry.FullName
          } else { continue }
          $fileStream = $entry.Open()
          try { $jarHash = (Get-FileHash -InputStream $fileStream -Algorithm SHA256).Hash }
          finally { $fileStream.Dispose() }
          if ($jarHash -ne (Get-FileHash -LiteralPath $src -Algorithm SHA256).Hash) { throw "Stale resource $src" }
      }
      foreach ($icon in 'water_empty','water_half','water_full','stamina_empty','stamina_half','stamina_full') {
          if ("assets/the_ancient_souls/textures/gui/sprites/hud/$icon.png" -notin $names) { throw "Missing $icon" }
      }
      $bad = @($names | Where-Object { $_ -match 'Tests(\$|\.)|EventTestsFixture|ClientSmoke|WorkshopFixture|tas_save_check|tas_background|tas_edges|tas_frames|dev/theancientsouls/(check|background)/|structure/(empty|site|den_site)\.nbt|GearCatalog|KitArt|ArmorIcons|WornArmor|BowArt|CrossbowArt|^mezz/|mezz_config|ferritecore|lithium|embeddium|sodium|modernfix|immediatelyfast|entityculling|moreculling|\.jar$' })
      if ($bad.Count -gt 0 -or ($names -match '^data/compat_test/|^data/minecraft/worldgen/world_preset/flat\.json$')) { throw "Unexpected test or dependency entries $bad" }
      $classes = @($names | Where-Object {$_ -match '\.class$'})
      $json = @($names | Where-Object {$_ -match '\.json$'})
      foreach ($entry in $json) {
        $reader = [IO.StreamReader]::new($archive.GetEntry($entry).Open())
        try { $null=$reader.ReadToEnd() | ConvertFrom-Json -AsHashtable } finally { $reader.Dispose() }
      }
      Write-Output "Jar verified: $($classes.Count) classes, $($json.Count) JSON files, $($jar.Length) bytes, no test or optimizer code"
    } finally { $archive.Dispose() }
    if ($VerifyJarOnly) { return }
    $hash = (Get-FileHash -LiteralPath $jar.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    New-Item -ItemType Directory -Path 'dist' -Force | Out-Null
    $dest = Join-Path 'dist' $jar.Name
    Copy-Item -LiteralPath $jar.FullName -Destination $dest
    if ((Get-FileHash $dest -Algorithm SHA256).Hash -ne $hash) { throw "Copy mismatch" }
    Set-Content -LiteralPath "$dest.sha256" -Value "$hash  $($jar.Name)" -Encoding ascii
    Write-Output "$dest $hash"

    $root = (Get-Location).Path
    if (!$GameplayOnly -and !$ModelsOnly) {
    # 17 UI comparisons, two additional states and three item art sheets.
    $galleryName = $jar.BaseName + '-ui-legacy.html'
    $galleryPath = Join-Path $root "dist/$galleryName"
    $html = Get-Content -Raw -Encoding utf8 -LiteralPath 'docs/UI-REVIEW.html'
    $pictures = [regex]::Matches($html, 'src="((?:ui-[0-9.]+/)?[a-z0-9_-]+\.png)"')
    if ($pictures.Count -ne 39) { throw 'Expected 39 images in the UI review' }
    $html = [regex]::Replace($html, 'src="((?:ui-[0-9.]+/)?[a-z0-9_-]+\.png)"', {
        param($picture)
        $path = Join-Path $root "docs/$($picture.Groups[1].Value)"
        $bytes = [IO.File]::ReadAllBytes($path)
        return 'src="data:image/png;base64,' + [Convert]::ToBase64String($bytes) + '"'
    })
    [IO.File]::WriteAllText($galleryPath, $html, [Text.UTF8Encoding]::new($false))
    $galleryHash = (Get-FileHash -LiteralPath $galleryPath -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -LiteralPath "$galleryPath.sha256" -Value "$galleryHash  $galleryName" -Encoding ascii
    Write-Output "$galleryName $galleryHash"

    }
    function Write-OfflineGallery([string]$suffix, [string]$page, [string[]]$prefix, [int]$expected) {
        $name = $jar.BaseName + "-$suffix.html"
        $destination = Join-Path $root "dist/$name"
        $markup = Get-Content -Raw -Encoding utf8 -LiteralPath "docs/$page.html"
        $folders = ($prefix | ForEach-Object { [regex]::Escape($_) }) -join '|'
        $pattern = 'src="((?:' + $folders + ')-[0-9.]+/[a-z0-9_-]+\.png)"'
        if ([regex]::Matches($markup, $pattern).Count -ne $expected) {
            throw "Expected $expected images in $page"
        }
        $markup = [regex]::Replace($markup, $pattern, {
            param($picture)
            $path = Join-Path $root "docs/$($picture.Groups[1].Value)"
            'src="data:image/png;base64,' + [Convert]::ToBase64String([IO.File]::ReadAllBytes($path)) + '"'
        })
        if ($markup -match '<img\b[^>]*\bsrc="(?!data:image/png;base64,)') {
            throw "Found unbundled images in $page"
        }
        [IO.File]::WriteAllText($destination,$markup,[Text.UTF8Encoding]::new($false))
        $hash = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant()
        Set-Content -LiteralPath "$destination.sha256" -Value "$hash  $name" -Encoding ascii
        Write-Output "$name $hash"
    }
    $atlasVersion = if (!$GameplayOnly) { $version } elseif ([version]$version -ge [version]'0.53.0') { '0.53.0' } else { '0.46.3' }
    & (Join-Path $PSScriptRoot 'Write-MobAtlas.ps1') -Check -Version $atlasVersion
    if ($GameplayOnly -and $version -in '0.54.3','0.54.4','0.54.5','0.54.6','0.55.0','0.55.1','0.55.2') {
        # These fixes have release notes but no new screenshot gallery.
        if (!(Test-Path -LiteralPath "docs/RELEASE-$version.md")) { throw 'Missing patch release notes' }
    } elseif ($GameplayOnly) {
        # Gameplay releases carry their own screenshots and do not recapture the creature atlas.
        if ($version -eq '0.54.2') {
            Write-OfflineGallery 'play' 'PLAY-0.54.2' 'play' 6
        } elseif ($version -eq '0.54.1') {
            Write-OfflineGallery 'play' 'PLAY-0.54.1' 'play' 12
        } elseif ($version -eq '0.54.0') {
            Write-OfflineGallery 'play' 'PLAY-0.54.0' 'play' 20
        } elseif ($version -eq '0.53.1') {
            Write-OfflineGallery 'play' 'PLAY-0.53.1' 'play' 9
        } elseif ($version -eq '0.53.0') {
            Write-OfflineGallery 'play' 'PLAY-0.53.0' @('play','fauna') 16
        } elseif ($version -eq '0.52.0') {
            Write-OfflineGallery 'play' 'PLAY-0.52.0' 'play' 16
        } elseif ($version -eq '0.51.0') {
            Write-OfflineGallery 'play' 'PLAY-0.51.0' 'play' 3
            & (Join-Path $PSScriptRoot 'Write-RLCraftReview.ps1') -Version $version
        } elseif ($version -eq '0.50.0') {
            Write-OfflineGallery 'play' 'PLAY-0.50.0' 'play' 8
            & (Join-Path $PSScriptRoot 'Write-RLCraftReview.ps1') -Version $version
        } elseif ($version -eq '0.49.0') {
            Write-OfflineGallery 'play' 'PLAY-0.49.0' 'play' 6
        } elseif ($version -eq '0.48.0') {
            Write-OfflineGallery 'play' 'PLAY-0.48.0' 'play' 10
        } elseif ($version -eq '0.47.1') {
            Write-OfflineGallery 'play' 'PLAY-0.47.1' 'play' 7
        } else {
            Write-OfflineGallery 'play' 'PLAY-0.47.0' 'play' 20
        }
    } elseif ([version]$version -ge [version]'0.46.1') {
        & (Join-Path $PSScriptRoot 'Write-AdultGallery.ps1') -Version $version
        Write-OfflineGallery 'atlas' 'FAUNA' @('fauna','guardian','adult') 485
    } else {
        Write-OfflineGallery 'atlas' 'FAUNA' @('fauna','guardian') 234
    }
    if (!$GameplayOnly -and !$ModelsOnly) {
    & (Join-Path $PSScriptRoot 'Write-PreviewGallery.ps1') -Check
    $captures = @(Get-ChildItem docs/ui-0.46.0 -File -Filter "*.png")
    Write-OfflineGallery 'ui' 'UI-0.46.0' 'ui' $captures.Count
    Write-OfflineGallery 'guardians' 'GUARDIANS' 'guardian' 9
    Write-OfflineGallery 'repairs' 'REPAIRS' 'repairs' 9
    Write-OfflineGallery 'rescue' 'RESCUE' 'rescue' 12
    Write-OfflineGallery 'runes' 'RUNES' 'runes' 12
    Write-OfflineGallery 'balance' 'BALANCE' 'balance' 15
    Write-OfflineGallery 'smith' 'SMITH' 'smith' 22
    Write-OfflineGallery 'guide' 'GUIDE' 'guide' 24
    Write-OfflineGallery 'myths' 'MYTHS' 'myths' 20
    Write-OfflineGallery 'field' 'FIELD' 'field' 10
    Write-OfflineGallery 'stations' 'STATIONS' 'stations' 20
    Write-OfflineGallery 'oases' 'OASES' 'oases' 9
    Write-OfflineGallery 'roads' 'ROADS' 'roads' 9
    Write-OfflineGallery 'relics' 'RELICS' 'relics' 9
    Write-OfflineGallery 'growth' 'GROWTH' 'growth' 9
    Write-OfflineGallery 'year' 'YEAR' 'year' 8
    Write-OfflineGallery 'sites' 'SITES' 'site' 7
    Write-OfflineGallery 'models' 'MOB-MODELS' 'ecology' 24
    Write-OfflineGallery 'equipment' 'KIT' 'kit' 8
    Write-OfflineGallery 'drakes' 'DRAKES' 'drakes' 6
    Write-OfflineGallery 'workshop' 'WORKSHOP' 'workshop' 8
    Write-OfflineGallery 'melee' 'MELEE' 'melee' 4
    Write-OfflineGallery 'aether' 'AETHER' 'aether' 4
    Write-OfflineGallery 'pendant' 'PENDANT' 'pendant' 8
    Write-OfflineGallery 'thornhorn' 'THORNHORN' 'thornhorn' 4
    Write-OfflineGallery 'tor' 'TOR' 'tor' 6

    }
    # Data pack only. Keep the test-only override and helper classes out of the sample.
    foreach ($example in @('highlands','forge','elites')) {
        $group = @{forge='workshop';highlands='balance';elites='elites'}[$example]
        $packName = $jar.BaseName + "-$example.zip"
        $packPath = Join-Path $root "dist/$packName"
        $sample = Join-Path $root "src/saveCheck/resources/samples/$example"
        $packEntries = @('pack.mcmeta',"data/the_ancient_souls/$group/defaults.json")
        $stream = [IO.File]::Open($packPath,[IO.FileMode]::Create)
        try {
            $pack = [IO.Compression.ZipArchive]::new($stream,[IO.Compression.ZipArchiveMode]::Create)
            try {
                foreach ($file in $packEntries) {
                    $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($pack,(Join-Path $sample $file),$file)
                }
            } finally { $pack.Dispose() }
        } finally { $stream.Dispose() }
        $pack = [IO.Compression.ZipFile]::OpenRead($packPath)
        try {
            if ($pack.Entries.Count -ne $packEntries.Count) { throw 'Unexpected files in sample pack' }
            foreach ($file in $packEntries) {
                $source = $pack.GetEntry($file).Open()
                try { $digest = (Get-FileHash -InputStream $source).Hash } finally { $source.Dispose() }
                if ($digest -ne (Get-FileHash -LiteralPath (Join-Path $sample $file)).Hash) { throw "Pack mismatch $file" }
            }
        } finally { $pack.Dispose() }
        $packHash = (Get-FileHash -LiteralPath $packPath).Hash.ToLowerInvariant()
        Set-Content -LiteralPath "$packPath.sha256" -Value "$packHash  $packName" -Encoding ascii
        Write-Output "$packName $packHash"
    }

    $sourceName = $jar.BaseName + '-source.zip'
    $sourcePath = Join-Path $root "dist/$sourceName"
    $inputs = @('README.md','试玩问题与修改建议.md','.github','docs','art','gradle','scripts','tools','src','gradlew','gradlew.bat',
            'build.gradle','gradle.properties','settings.gradle','TEMPLATE_LICENSE.txt','.gitignore','.gitattributes')
    $files = foreach ($entry in $inputs) { Get-ChildItem -LiteralPath $entry -File -Recurse -Force }
    $files = @($files | Sort-Object -Property FullName -Unique)
    $stream = [IO.File]::Open($sourcePath,[IO.FileMode]::Create)
    try {
        $archive = [IO.Compression.ZipArchive]::new($stream,[IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($file in $files) {
                $relative = [IO.Path]::GetRelativePath($root, $file.FullName).Replace('\','/')
                if ($relative -match '^\.\.|^(\.gradle|build|run|dist)/|\.class$') { throw "Unexpected source file $relative" }
                $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $file.FullName, $relative)
            }
        } finally { $archive.Dispose() }
    } finally { $stream.Dispose() }
    $zip = [IO.Compression.ZipFile]::OpenRead($sourcePath)
    try {
        if ($zip.Entries.Count -ne $files.Count) { throw 'Source count mismatch' }
        foreach ($name in 'gradlew','gradlew.bat','gradle/wrapper/gradle-wrapper.jar','build.gradle',
            'src/main/java/dev/theancientsouls/TheAncientSouls.java','src/gameTest/java/dev/theancientsouls/LoadoutTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/SaveCheck.java','docs/VALIDATION.md','docs/UI-REVIEW.html','docs/ACCESSORIES.md','tools/Verify-Save.ps1',
            'gradle/jei.json','tools/Get-Jei.ps1','src/saveCheck/java/dev/theancientsouls/check/JeiCheck.java',
            'src/saveCheck/java/dev/theancientsouls/check/ReviewShots.java','src/saveCheck/java/dev/theancientsouls/check/ItemProof.java',
            'src/backgroundClient/java/dev/theancientsouls/background/HiddenWindow.java',
            'src/backgroundClient/java/dev/theancientsouls/background/NoCursorCapture.java',
            'src/backgroundClient/java/dev/theancientsouls/background/SilentAudio.java',
            'src/backgroundClient/java/dev/theancientsouls/background/SilentNarrator.java',
            'src/backgroundClient/resources/tas_background.mixins.json',
            'docs/ECOLOGY.md','docs/ecology-0.5.0/cave.png','docs/ecology-0.5.0/tomb.png',
            'tools/GenerateMobArt.java','tools/Test-MobArt.ps1','art/mobs/siltjaw.pixels','docs/MOB-ART.md','docs/MOB-MODELS-0.5.1.html',
            'docs/ecology-0.5.2/river.png','docs/ecology-0.5.2/ridge_turn.png','docs/validation-0.5.2.txt',
            'src/saveCheck/java/dev/theancientsouls/check/FaunaBench.java','docs/fauna-0.5.2.csv',
            'src/gameTest/resources/data/the_ancient_souls/structure/den_site.nbt',
            'docs/DRAKES-0.7.0.html','docs/MOB-MODELS-0.7.0.html',
            'docs/drakes-0.8.0/ecology_drake_breath.png','docs/ecology-0.8.0/cave_turn.png',
            'docs/workshop-0.8.0/workshop_batch.png','docs/melee-0.8.0/melee_hands.png',
            'docs/aether-0.9.0/aether_entrance.png','docs/pendant-0.9.0/pendant_light.png',
            'docs/FAUNA.html','tools/MobAtlas.html','tools/Write-MobAtlas.ps1','docs/fauna-0.10.0/horn_turn.png',
            'docs/fauna-0.11.0/horn_turn.png','docs/fauna-0.11.0/drake.png','docs/VALIDATION-0.11.0.md','docs/validation-0.12.0.txt',
            'docs/GROWTH.html','docs/growth-0.12.0/growth_axe.png','docs/growth-0.12.0/en_growth_enchanting.png',
            'docs/VALIDATION-0.13.0.md','docs/validation-0.14.0.txt','docs/GUARDIANS.html',
            'docs/VALIDATION-0.18.0.md','docs/validation-0.19.0.txt','docs/RESCUE.html',
            'docs/rescue-0.19.0/rescue_choice.png','docs/rescue-0.19.0/rescue_first_en.png','docs/rescue-0.19.0/rescue_armor.png',
            'src/saveCheck/java/dev/theancientsouls/check/RescueCheck.java',
            'src/saveCheck/resources/tas_frames.mixins.json','src/saveCheck/java/dev/theancientsouls/check/mixin/FrameProbe.java',
            'docs/VALIDATION-0.29.0.md','docs/HANDOFF-0.29.0.md','docs/validation-0.29.1.txt','docs/opening-0.29.0.csv',
            'src/saveCheck/java/dev/theancientsouls/check/CullingCheck.java','docs/culling-0.29.1/culling_tas_FRONT.png',
            'docs/culling-0.29.1/culling_ferritecore+lithium+embeddium_WEST.png',
            'docs/culling-0.29.1/culling_ferritecore+lithium+sodium+entityculling+moreculling_TURN.png',
            'docs/VALIDATION-0.28.0.md','docs/HANDOFF-0.28.0.md','docs/MYTHS-0.28.0.html',
            'docs/myths-0.29.0/redcrag_drake_adult_dive.png','docs/myths-0.29.0/mistkirin_scale.png','docs/myths-0.29.0/tidecoil_scale.png',
            'tools/RouteSamples.ps1','tools/Summarize-Route.ps1','src/saveCheck/java/dev/theancientsouls/check/MythScaleShots.java',
            'docs/MYTHS.html','docs/myths-0.28.0/redcrag_drake_dive.png','docs/validation-0.28.0.txt',
            'docs/HANDOFF-0.27.0.md','docs/VALIDATION-0.27.0.md','art/mobs/tidecoil.pixels','art/mobs/mistkirin.pixels',
            'src/saveCheck/java/dev/theancientsouls/check/MythShots.java','src/saveCheck/java/dev/theancientsouls/check/MythHabitat.java',
            'docs/FIELD.html','docs/field-0.27.0/den_surface.png','docs/field-0.27.0/camp_sodium.png',
            'docs/validation-0.27.0.txt','docs/dens-0.27.0.csv','docs/opening-0.27.0.csv','docs/camp-0.27.0.csv',
            'docs/VALIDATION-0.26.0.md','docs/HANDOFF-0.26.0.md','tools/Measure-Dens.ps1',
            'src/saveCheck/java/dev/theancientsouls/check/SourceReload.java','src/saveCheck/java/dev/theancientsouls/check/StationDuo.java',
            'src/saveCheck/java/dev/theancientsouls/check/CampSoak.java','src/saveCheck/java/dev/theancientsouls/check/LegacySnapshot.java',
            'docs/STATIONS.html','docs/stations-0.26.0/review_book.png','docs/stations-0.26.0/ledger_split_en.png',
            'docs/validation-0.26.0.txt','docs/dens-0.26.0.csv','docs/opening-0.26.0.csv','docs/BENCHMARK-0.25.0.md',
            'docs/PROJECT-OVERVIEW-BLIND-REVIEW-0.42.0.md','docs/CONTRACT-0.42.0.md','docs/RELEASE-0.42.0.md',
            'docs/CONTRACT-0.46.0.md','docs/RELEASE-0.46.0.md','docs/validation-0.46.0.txt','docs/BESTIARY.md',
            'docs/PROJECT-OVERVIEW-BLIND-REVIEW-0.46.0.md','docs/UI-0.46.0.html','tools/Write-PreviewGallery.ps1',
            'docs/CONTRACT-0.44.0.md','docs/RELEASE-0.44.0.md','docs/validation-0.44.0.txt',
            'docs/PROJECT-OVERVIEW-BLIND-REVIEW-0.44.0.md','docs/CARTOGRAPHY.md','docs/UI-0.44.0.html',
            'docs/ui-0.44.0/01_cartography_zh_overworld.png','art/ui/hud.pixels','tools/GenerateHudArt.java',
            'src/saveCheck/java/dev/theancientsouls/check/MapDuo.java',
            'src/saveCheck/java/dev/theancientsouls/check/MapBenchmark.java',
            'src/saveCheck/java/dev/theancientsouls/check/CartographyCheck.java',
            'src/saveCheck/java/dev/theancientsouls/check/CartographyLegacy.java',
            'docs/UI-0.43.0.html','docs/ui-0.43.0/events_zh_quote3.png','docs/RELEASE-0.43.0.md',
            'docs/CALIBRATION-0.42.0.md','docs/validation-0.42.0.txt','docs/alignment-0.42.0/gear-matrix.csv',
            'docs/guardian-0.42.0/guardian_snow_battle.png','docs/alignment-0.42.0/eventbench.csv',
            'src/gameTest/java/dev/theancientsouls/accessories/RingRemainsTests.java',
            'docs/alignment-0.42.0/opening.csv','docs/alignment-0.42.0/opening.jsonl',
            'docs/alignment-0.42.0/controls_en_rebound.png','docs/alignment-0.42.0/cargo_waystone_zh.png',
            'docs/alignment-0.42.0/temper_zh_special.png','src/saveCheck/java/dev/theancientsouls/check/ColdCheck.java',
            'src/saveCheck/java/dev/theancientsouls/check/CueCheck.java','src/gameTest/java/dev/theancientsouls/equipment/GearAlignmentTests.java',
            'docs/PROJECT-OVERVIEW-BLIND-REVIEW-0.41.0.md','docs/events-0.41.0/dens.txt',
            'docs/CONTRACT-0.41.0.md','docs/WORLD-EVENTS.md','docs/CALIBRATION-0.41.0.md','docs/RELEASE-0.41.0.md','docs/validation-0.41.0.txt',
            'docs/events-0.41.0/events_en_almanac.png','docs/events-0.41.0/events_zh_active.png',
            'docs/events-0.41.0/opening.csv','docs/events-0.41.0/opening.jsonl','docs/events-0.41.0/eventbench.csv',
            'src/saveCheck/java/dev/theancientsouls/check/EventSurvey.java','src/saveCheck/java/dev/theancientsouls/check/EventBench.java',
            'src/gameTest/java/dev/theancientsouls/events/EventDeliveryTests.java','src/gameTest/java/dev/theancientsouls/events/EventChunkTests.java',
            'src/gameTest/java/dev/theancientsouls/events/EventArrowTests.java','src/main/java/dev/theancientsouls/events/EventBounty.java',
            'docs/CONTRACT-0.40.0.md','docs/PROGRESSION.md','docs/RELEASE-0.40.0.md','docs/validation-0.40.0.txt',
            'docs/progression-0.40.0/progression_en_growth.png','docs/progression-0.40.0/progression_zh_body.png',
            'src/saveCheck/resources/tas_edges.mixins.json','src/saveCheck/java/dev/theancientsouls/check/ProgressionEdges.java',
            'src/saveCheck/java/dev/theancientsouls/check/ProgressionCheck.java','src/saveCheck/java/dev/theancientsouls/check/ProgressionSeed.java',
            'src/gameTest/java/dev/theancientsouls/enchant/WorkshopWearTests.java','src/gameTest/java/dev/theancientsouls/trauma/CourseDoseTests.java',
            'src/main/java/dev/theancientsouls/equipment/ArmorSets.java','src/main/java/dev/theancientsouls/potential/Potential.java',
            'src/main/java/dev/theancientsouls/enchant/RuneTiers.java','docs/PROJECT-OVERVIEW.md','docs/REALMS.md','docs/RELEASE-0.39.0.md','docs/fauna-0.39.0/veil_ray_windup.png',
            'src/main/java/dev/theancientsouls/realms/RealmPiece.java','src/saveCheck/java/dev/theancientsouls/check/RealmCheck.java',
            'docs/DELVES.md','docs/RELEASE-0.38.0.md','docs/fauna-0.38.0/star_weaver_windup.png',
            'src/main/java/dev/theancientsouls/delve/DelvePiece.java','src/saveCheck/java/dev/theancientsouls/check/DelveCheck.java',
            'docs/EXPEDITION.md','docs/RELEASE-0.37.0.md','docs/fauna-0.37.0/lurker_strike.png',
            'docs/routes-0.25.0.csv','docs/guide-0.26.0/guide_steel_en.png','docs/VALIDATION-0.25.0.md',
            'docs/ALLOYS.md','docs/VALIDATION-0.24.0.md','docs/validation-0.25.0.txt','docs/smith-0.25.0/review_alloys.png',
            'docs/smith-0.25.0/review_kit.png','tools/Measure-Ores.ps1','docs/VALIDATION-0.23.0.md','docs/validation-0.24.0.txt','docs/ELITES.md','docs/smith-0.24.0/duo_before.png',
            'docs/smith-0.24.0/smith_anvil_en.png','tools/Measure-Opening.ps1','tools/Measure-Route.ps1',
            'src/saveCheck/resources/samples/elites/pack.mcmeta','src/saveCheck/resources/samples/elites/data/the_ancient_souls/elites/defaults.json',
            'src/main/java/dev/theancientsouls/ecology/EliteConfig.java','src/main/java/dev/theancientsouls/ecology/EliteRules.java',
            'src/gameTest/java/dev/theancientsouls/remains/RemainsCheckpointTests.java',
            'docs/VALIDATION-0.22.0.md','docs/validation-0.23.0.txt','docs/SMITH.html','docs/WORKSHOP-RULES.md','docs/HANDOFF.md',
            'docs/smith-0.23.0/smith_materials.png','docs/smith-0.23.0/smith_runes_en.png',
            'src/saveCheck/java/dev/theancientsouls/check/SmithCheck.java','src/gameTest/java/dev/theancientsouls/enchant/WorkshopRuneTests.java',
            'src/gameTest/java/dev/theancientsouls/equipment/PartGradesTests.java','src/main/java/dev/theancientsouls/workshop/Workshop.java',
            'src/saveCheck/resources/samples/forge/pack.mcmeta','src/saveCheck/resources/samples/forge/data/the_ancient_souls/workshop/defaults.json',
            'docs/VALIDATION-0.21.0.md','docs/validation-0.22.0.txt','docs/GUIDE.html','docs/GUIDE.md',
            'docs/guide-0.22.0/guide_skip.png','docs/guide-0.22.0/guide_pack_en.png',
            'src/saveCheck/java/dev/theancientsouls/check/GuideCheck.java','src/gameTest/java/dev/theancientsouls/guide/GuideTests.java',
            'src/main/java/dev/theancientsouls/guide/Milestone.java','src/main/java/dev/theancientsouls/guide/GuideDiscovery.java',
            'src/main/java/dev/theancientsouls/clienthud/GuideBook.java','src/main/java/dev/theancientsouls/clienthud/GuideScreen.java',
            'src/main/java/dev/theancientsouls/clienthud/GuideRecipes.java',
            'docs/VALIDATION-0.20.0.md','docs/validation-0.21.0.txt','docs/BALANCE.html','docs/RULES.md',
            'docs/balance-0.21.0/balance_example.png','docs/balance-0.21.0/balance_reopen_en.png',
            'src/saveCheck/java/dev/theancientsouls/check/BalanceCheck.java','src/saveCheck/java/dev/theancientsouls/check/BalanceDuo.java',
            'src/saveCheck/resources/samples/highlands/pack.mcmeta','src/saveCheck/resources/samples/highlands/data/the_ancient_souls/balance/defaults.json',
            'src/main/java/dev/theancientsouls/balance/Balance.java','src/main/java/dev/theancientsouls/balance/Rules.java',
            'src/main/java/dev/theancientsouls/balance/RuleCodec.java','src/main/resources/data/the_ancient_souls/balance/defaults.json',
            'src/gameTest/java/dev/theancientsouls/balance/RuleCodecTests.java','src/gameTest/java/dev/theancientsouls/souls/PricedSkillTests.java',
            'src/gameTest/java/dev/theancientsouls/combat/StaminaRuleTests.java','src/gameTest/java/dev/theancientsouls/enchant/BookPriceTests.java',
            'docs/VALIDATION-0.19.0.md','docs/validation-0.20.0.txt','docs/RUNES.html',
            'docs/runes-0.20.0/runes_confirm.png','docs/runes-0.20.0/runes_rotate_en.png','docs/runes-0.20.0/runes_conflict.png',
            'src/saveCheck/java/dev/theancientsouls/check/RuneJourney.java','src/saveCheck/java/dev/theancientsouls/check/LedgerCheck.java',
            'src/main/java/dev/theancientsouls/enchant/BookPlan.java','src/main/java/dev/theancientsouls/enchant/BookOverlay.java',
            'src/gameTest/java/dev/theancientsouls/enchant/ConflictTests.java','src/gameTest/java/dev/theancientsouls/enchant/BookPlanTests.java',
            'src/gameTest/java/dev/theancientsouls/enchant/LedgerTransactionTests.java','src/gameTest/java/dev/theancientsouls/materials/AssemblyConflictTests.java',
            'src/main/java/dev/theancientsouls/trauma/Care.java','src/main/java/dev/theancientsouls/trauma/CareRequest.java',
            'src/main/java/dev/theancientsouls/equipment/LocalArmor.java','src/main/java/dev/theancientsouls/equipment/LocalArmorTooltip.java',
            'src/gameTest/java/dev/theancientsouls/trauma/CareTests.java','src/gameTest/java/dev/theancientsouls/equipment/ArmorWearTests.java',
            'src/gameTest/java/dev/theancientsouls/equipment/LocalArmorTests.java',
            'docs/VALIDATION-0.17.0.md','docs/validation-0.18.0.txt','docs/REPAIRS.html',
            'docs/repairs-0.18.0/repairs_guard.png','docs/repairs-0.18.0/repairs_secondary.png','docs/repairs-0.18.0/repairs_split.png',
            'src/main/java/dev/theancientsouls/mixin/AnvilMenuMixin.java','src/main/java/dev/theancientsouls/enchant/AnvilScreenMixin.java',
            'src/main/java/dev/theancientsouls/equipment/AnvilRepairs.java','src/main/java/dev/theancientsouls/equipment/RepairSelection.java',
            'src/main/java/dev/theancientsouls/equipment/RepairOverlay.java','src/main/java/dev/theancientsouls/equipment/FieldRepair.java',
            'src/gameTest/java/dev/theancientsouls/equipment/AnvilMenuTests.java','src/gameTest/java/dev/theancientsouls/equipment/AnvilRepairsTests.java',
            'src/gameTest/java/dev/theancientsouls/equipment/FieldRepairTests.java','src/gameTest/java/dev/theancientsouls/equipment/DetachedHoningTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/AnvilCheck.java','src/saveCheck/java/dev/theancientsouls/check/FieldServiceCheck.java',
            'docs/VALIDATION-0.16.0.md','docs/validation-0.17.0.txt','docs/OASES.html',
            'docs/oases-0.17.0/oases_mesa.png','docs/oases-0.17.0/oases_ranges.png','docs/oases-0.17.0/oases_boil.png',
            'src/main/java/dev/theancientsouls/world/Oasis.java','src/main/java/dev/theancientsouls/world/OasisBank.java',
            'src/main/java/dev/theancientsouls/world/OasisPlot.java','src/main/java/dev/theancientsouls/mixin/ChunkUnloadMixin.java',
            'src/main/java/dev/theancientsouls/survival/ThermalExposure.java',
            'src/gameTest/java/dev/theancientsouls/world/OasisTests.java','src/gameTest/java/dev/theancientsouls/performance/ChunkUnloadTests.java',
            'src/gameTest/java/dev/theancientsouls/survival/ThermalExposureTests.java','src/gameTest/java/dev/theancientsouls/survival/FieldWaterTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/ChunkTravel.java','src/saveCheck/java/dev/theancientsouls/check/OasisSurvey.java',
            'src/saveCheck/java/dev/theancientsouls/check/OasisWater.java',
            'docs/VALIDATION-0.15.0.md','docs/validation-0.16.0.txt','docs/ROADS.html',
            'docs/roads-0.16.0/roads_purchase.png','docs/roads-0.16.0/roads_private.png',
            'docs/fauna-0.16.0/river_bite.png','docs/fauna-0.16.0/horn_under.png','docs/fauna-0.16.0/drake_bite.png',
            'src/main/java/dev/theancientsouls/travel/VillageWaystones.java',
            'src/main/java/dev/theancientsouls/travel/VillagePlot.java','src/main/java/dev/theancientsouls/travel/VillagePost.java',
            'src/gameTest/java/dev/theancientsouls/travel/VillagePostTests.java',
            'src/gameTest/java/dev/theancientsouls/travel/ArrivalTests.java',
            'src/gameTest/java/dev/theancientsouls/exploration/CartographerTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/RoadDuo.java',
            'src/saveCheck/java/dev/theancientsouls/check/VillageSurvey.java','src/saveCheck/java/dev/theancientsouls/check/VillageRoute.java',
            'docs/VALIDATION-0.14.0.md','docs/validation-0.15.0.txt','docs/RELICS.html','tools/Test-Duo.ps1',
            'docs/relics-0.15.0/relics_owner.png','docs/relics-0.15.0/en_relics_frame.png',
            'docs/fauna-0.15.0/basalt.png','docs/fauna-0.15.0/basalt_turn.png','docs/fauna-0.15.0/basalt_cold.png',
            'src/main/java/dev/theancientsouls/remains/MemorialScreen.java',
            'src/main/java/dev/theancientsouls/remains/Memorials.java',
            'src/main/java/dev/theancientsouls/remains/MemorialPage.java',
            'src/gameTest/java/dev/theancientsouls/remains/MemorialPageTests.java',
            'src/gameTest/java/dev/theancientsouls/remains/RemainsSafetyTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/MemorialAudit.java',
            'src/saveCheck/java/dev/theancientsouls/check/DuoCheck.java',
            'src/saveCheck/java/dev/theancientsouls/check/DuoKit.java',
            'src/saveCheck/java/dev/theancientsouls/check/DuoScenario.java',
            'src/saveCheck/java/dev/theancientsouls/check/PackPeekCheck.java',
            'docs/guardian-0.14.0/guardian_sky_side.png','art/mobs/iskar.pixels','art/mobs/volkar.pixels','art/mobs/celos.pixels',
            'src/gameTest/java/dev/theancientsouls/bosses/GuardianDuelTests.java',
            'src/gameTest/java/dev/theancientsouls/bosses/GuardianRetreatTests.java',
            'src/gameTest/java/dev/theancientsouls/bosses/GuardianRosterTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/GuardianShots.java',
            'docs/VALIDATION-0.12.0.md','docs/validation-0.13.0.txt','docs/YEAR.html',
            'docs/year-0.13.0/year_orchard.png','docs/year-0.13.0/en_year_dry.png',
            'src/main/java/dev/theancientsouls/clienthud/AlmanacScreen.java','src/main/java/dev/theancientsouls/food/GourdHarvest.java',
            'src/main/java/dev/theancientsouls/food/CampKitchen.java','src/main/java/dev/theancientsouls/food/BerryHarvest.java',
            'src/saveCheck/java/dev/theancientsouls/check/OrchardCheck.java','src/saveCheck/java/dev/theancientsouls/check/YearCheck.java',
            'src/gameTest/java/dev/theancientsouls/food/CampKitchenTests.java','src/gameTest/java/dev/theancientsouls/food/BerryHarvestTests.java',
            'src/gameTest/java/dev/theancientsouls/food/GourdHarvestTests.java','src/gameTest/java/dev/theancientsouls/food/FarmYearTests.java',
            'src/gameTest/java/dev/theancientsouls/WinterStoresTests.java','src/gameTest/java/dev/theancientsouls/world/ClimateBoundaryTests.java',
            'src/main/java/dev/theancientsouls/souls/SkillPreview.java','src/main/java/dev/theancientsouls/souls/SkillEffects.java',
            'src/main/java/dev/theancientsouls/souls/Angling.java','src/main/java/dev/theancientsouls/mixin/FishingWaitMixin.java',
            'src/saveCheck/java/dev/theancientsouls/check/GrowthCheck.java',
            'src/gameTest/java/dev/theancientsouls/GrowthContinuityTests.java','src/gameTest/java/dev/theancientsouls/souls/SkillPreviewTests.java',
            'src/gameTest/java/dev/theancientsouls/souls/AnglingTests.java','src/gameTest/java/dev/theancientsouls/food/FoodBonemealTests.java',
            'src/gameTest/java/dev/theancientsouls/materials/CraftingSkillTests.java','src/gameTest/java/dev/theancientsouls/enchant/RuneRecoveryFeeTests.java',
            'docs/VALIDATION-0.10.0.md','docs/validation-0.11.0.txt','docs/SITES.html','docs/EXPLORATION.md',
            'docs/site-0.11.0/site_24_ruin.png','docs/site-0.11.0/site_map.png','docs/site-0.11.0/site_return.png',
            'src/saveCheck/java/dev/theancientsouls/check/SiteTradeCheck.java','src/saveCheck/java/dev/theancientsouls/check/SiteSurvey.java',
            'src/saveCheck/java/dev/theancientsouls/check/ExploringOpening.java',
            'src/gameTest/java/dev/theancientsouls/landmarks/WayfarerTests.java',
            'src/gameTest/java/dev/theancientsouls/exploration/SiteMapTests.java',
            'docs/VALIDATION-0.9.0.md','docs/validation-0.10.0.txt','docs/THORNHORN.html','docs/TOR.html','docs/HUNTING.md',
            'docs/thornhorn-0.10.0/thornhorn_staged_close.png','docs/tor-0.10.0/tor_24_guard.png','art/mobs/thornhorn.pixels',
            'src/saveCheck/java/dev/theancientsouls/check/HuntingOpening.java','src/saveCheck/java/dev/theancientsouls/check/TorSurvey.java',
            'src/saveCheck/java/dev/theancientsouls/check/ThornhornSurvey.java',
            'src/gameTest/java/dev/theancientsouls/ecology/CopperTorTests.java','src/gameTest/java/dev/theancientsouls/ecology/ThornhornTests.java',
            'src/gameTest/java/dev/theancientsouls/materials/ComponentIngredientTests.java','src/gameTest/java/dev/theancientsouls/materials/AnimalHarvestTests.java',
            'src/gameTest/java/dev/theancientsouls/enchant/AnimalPartTests.java',
            'docs/validation-0.9.0.txt','docs/VALIDATION-0.8.0.md','docs/AETHER.html','docs/PENDANT.html',
            'src/saveCheck/java/dev/theancientsouls/check/AetherSurvey.java','src/saveCheck/java/dev/theancientsouls/check/PendantShots.java',
            'src/gameTest/java/dev/theancientsouls/world/AetherCavernTests.java','src/gameTest/java/dev/theancientsouls/ecology/AetherOreTests.java',
            'src/gameTest/java/dev/theancientsouls/accessories/AetherAmuletTests.java','src/gameTest/java/dev/theancientsouls/enchant/AetherBindingTests.java',
            'tools/GenerateAetherArt.java','docs/validation-0.8.0.txt','docs/VALIDATION-0.7.0.md','docs/WORKSHOP.html','docs/MELEE.html',
            'src/saveCheck/java/dev/theancientsouls/check/WorkshopShots.java','src/saveCheck/java/dev/theancientsouls/check/MeleeShots.java',
            'src/gameTest/java/dev/theancientsouls/materials/WorkshopMenuTests.java','src/gameTest/java/dev/theancientsouls/materials/AssemblyPlanTests.java',
            'src/saveCheck/java/dev/theancientsouls/check/MeleeGripCheck.java',
            'art/mobs/redcrag_drake.pixels','docs/VALIDATION-0.6.0.md','docs/validation-0.7.0.txt','docs/DRAKES.html',
            'docs/drakes-0.7.0/ecology_drake_breath.png','docs/drakes-0.7.0/den_surface.png','docs/drakes-0.7.0/den_deep.png',
            'src/saveCheck/java/dev/theancientsouls/check/DrakeSurvey.java','src/saveCheck/java/dev/theancientsouls/check/MiningOpening.java',
            'src/gameTest/java/dev/theancientsouls/DrakeScaleTests.java','src/gameTest/java/dev/theancientsouls/ecology/RedcragDrakeTests.java',
            'src/gameTest/java/dev/theancientsouls/landmarks/DrakeDenTests.java',
            'docs/VALIDATION-0.5.2.md','docs/validation-0.6.0.txt','docs/KIT.html','docs/kit-0.6.0/armor.png',
            'docs/kit-0.6.0/aim.png','tools/kitart/KitArt.java','tools/kitart/ArmorIcons.java','tools/kitart/WornArmor.java',
            'tools/kitart/BowArt.java','tools/kitart/CrossbowArt.java',
            'src/saveCheck/java/dev/theancientsouls/check/KitRange.java','src/saveCheck/java/dev/theancientsouls/check/KitMigration.java',
            'docs/MOB-MODELS.html','docs/MOB-MODELS-0.5.2.html','docs/ecology-0.7.0/river.png','docs/ecology-0.7.0/forest_turn.png','docs/ecology-0.5.1/river.png','docs/ecology-0.5.1/river-before.png',
            'src/saveCheck/java/dev/theancientsouls/check/MobPixelCheck.java',
            'src/saveCheck/java/dev/theancientsouls/check/WetlandSurvey.java',
            'docs/ecology-0.5.0/forest.png','docs/ecology-0.5.0/field.png','tools/CheckDens.java',
            'src/saveCheck/java/dev/theancientsouls/check/EcologyShots.java','gradle/optimizers.json',
            'docs/routes-0.5.0.csv','docs/BENCHMARK-0.5.0.md','tools/Measure-Route.ps1',
            'tools/GenerateGearArt.java','tools/gear-originals.tsv','docs/PHASE2.md','docs/PHASE2-PLAN-r225.md','docs/ITEM-ART.md','docs/item-parts.png','docs/item-art.png','docs/item-art.csv',
            'src/saveCheck/java/dev/theancientsouls/check/HarvestCheck.java','src/saveCheck/java/dev/theancientsouls/check/OpeningCheck.java') {
            if (!$zip.GetEntry($name)) { throw "Source missing $name" }
        }
        Write-Output "Verified $($zip.Entries.Count) files in $sourceName"
    } finally { $zip.Dispose() }
    $sourceHash = (Get-FileHash -LiteralPath $sourcePath -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-Content -LiteralPath "$sourcePath.sha256" -Value "$sourceHash  $sourceName" -Encoding ascii
    Write-Output "$sourceName $sourceHash"
} finally {
    Pop-Location
}
