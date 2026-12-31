#requires -Version 7.0
<#
.SYNOPSIS
从空手出生到首件金属部件。默认依次测平原、雪原、沙漠的采矿、狩猎和驿站探索。
.DESCRIPTION
每次使用全新困难生存世界。固定出生半径为 0，开启自然刷怪和立即重生，首次死亡记失败。
客户端隐藏静音。脚本在已加载地形上寻路，自动移动和瞄准，调用服务端生存交互和菜单点击。
计时从客户端就绪后服务端确认空背包开始，单位为游戏刻。bed 为做床，set_bed 为铺床，
water 为验证饮水，blade 为首次做成金属剑刃，sword 为装配完成。两次操作可能在同一刻。
spent 为各次已完成操作的库存净减少量，木棍包括燃料，水分与饱食度是阶段读数。
失败行只保留已有的检查点及消耗。首次重伤为 -1 表示截止该检查点未观察到重伤。
默认使用历史开挖方向，沙漠采矿另备修补包。方向和备料策略列入 CSV 以便复测。
.EXAMPLE
.\tools\Measure-Opening.ps1 -Offline -Sample -Seed 9,24,55 -Cautious -SurfaceWater -FieldRepair on -DigDirection north
.EXAMPLE
.\tools\Measure-Opening.ps1 -Offline -Seed 24 -Route mining
.EXAMPLE
.\tools\Measure-Opening.ps1 -Offline -Runs 3 -FieldRepair on -DigDirection west
#>
[CmdletBinding()]
param(
    [switch]$Offline,
    [switch]$Sample,
    [switch]$Cautious,
    [switch]$SurfaceWater,
    [long[]]$Seed = @(9,24,55),
    [ValidateSet('mining','hunting','exploration')][string[]]$Route = @('mining','hunting','exploration'),
    [ValidateRange(1,10)][int]$Runs = 1,
    [ValidateSet('auto','north','south','east','west')][string]$DigDirection = 'auto',
    [ValidateSet('auto','on','off')][string]$FieldRepair = 'auto'
)
$ErrorActionPreference = 'Stop'
if ($Sample) {
    if ($PSBoundParameters.ContainsKey('Route') -and ($Route.Count -ne 1 -or $Route[0] -ne 'mining')) {
        throw 'Sample stops at the first two mined ingots'
    }
    $Route = @('mining')
}
$PSNativeCommandUseErrorActionPreference = $false  # Retain failed attempts and continue the matrix.

function Test-OpeningEvidence([string[]]$Lines, $Data, $ExitCode, $PathName, $WorldSeed) {
    if ($Lines -match '^TAS_OPEN_DEATH ') { return 'death' }
    if ($Lines -match '^TAS_OPEN_FAILED ') { return 'route_failed' }
    if ($ExitCode -ne 0 -or !($Lines -match '^TAS_CHECK_OK opening clean shutdown$') -or
        !($Lines -match '^TAS_BACKGROUND_CLOSED visible=0 focused=0 cursor=normal$')) { return 'client_failed' }
    if ($Sample) {
        if ($Data.route -ne 'mining' -or $Data.seed -ne $WorldSeed -or $Data.climate -notin 'mild','cold','hot' -or
            $Data.metal -notin 'iron','copper' -or !($Lines -match "^TAS_OPEN_SAMPLE_OK ingots=2 metal=$($Data.metal)$") -or
            !($Lines -match '^TAS_MINE_VEIN ') -or $Data.manual_axes -ne 1 -or $Data.manual_picks -ne 3 -or
            $Data.ore_spent -ne 2 -or $Data.furnace_stone_spent -ne 8 -or !$Data.distance) { return 'invalid_sample' }
        $previous = 0
        foreach ($name in 'table','axe','pick','water','water_verified','bed','set_bed','source','furnace_start','ingots') {
            $value = $Data["${name}_tick"]
            if ($null -eq $value -or $value -lt $previous) { return 'invalid_time' }
            $previous = $value
        }
        return 'passed'
    }
    if ($Data.route -ne $PathName -or $Data.seed -ne $WorldSeed -or $Data.climate -notin 'mild','cold','hot' -or
        $Data.metal -notin 'iron','copper','frost_iron' -or !($Lines -match "^TAS_OPEN_OK $PathName=$($Data.metal) elapsed=$($Data.sword_tick) ") -or
        !($Lines -match '^TAS_GUIDE_FIELD flags=.+ essentials=10 noGuideOpened=true$')) { return 'missing_evidence' }
    $picks = if ($PathName -eq 'exploration') { 1 } else { 3 }
    if ($Data.manual_axes -ne 1 -or $Data.manual_picks -ne $picks -or $Data.manual_swords -ne 1 -or
        !$Data.blade_item -or $Data.source_tick -le 0 -or $Data.source_tick -gt $Data.furnace_start_tick -or
        $Data.water_verified_tick -le 0 -or $Data.water_verified_tick -gt $Data.bed_tick) { return 'invalid_evidence' }
    $expected = @{ '9'='mild'; '24'='cold'; '55'='hot' }[[string]$WorldSeed]
    if ($expected -and $expected -ne $Data.climate) { return 'spawn_changed' }
    $previous = 0
    foreach ($name in 'table','axe','pick','bandage','fire','water','bed','set_bed','furnace_start','ingots','blade','sword') {
        $value = $Data["${name}_tick"]
        if ($null -eq $value -or $value -lt $previous) { return 'invalid_time' }
        $previous = $value
    }
    if ($Data.stone_spent -lt 4 -or $Data.fiber_spent -lt 24 -or $Data.logs_spent -lt 2 -or $Data.sticks_spent -lt 7) {
        return 'missing_supplies'
    }
    if ($PathName -eq 'hunting') {
        if (!($Lines -match '^TAS_HUNT_KILL ') -or $Data.shells_spent -ne 2 -or $Data.ore_spent -ne 0) { return 'invalid_hunt' }
    } elseif ($Data.ore_spent -ne 2 -or $Data.shells_spent -ne 0) { return 'invalid_ore' }
    if ($PathName -eq 'mining' -and !($Lines -match '^TAS_MINE_VEIN ')) { return 'missing_vein' }
    if ($PathName -eq 'exploration') {
        if (!($Lines -match '^TAS_RUIN_CACHE ') -or $Data.charcoal_spent -ne 1 -or $Data.furnace_stone_spent -ne 0) {
            return 'invalid_cache'
        }
    } elseif ($Data.furnace_stone_spent -ne 8 -or $Data.charcoal_spent -ne 0) { return 'invalid_furnace' }
    return 'passed'
}

Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    $flags = @('--console=plain')
    if ($Offline) { $flags += '--offline' }
    & .\gradlew.bat @flags build prepareClientRun
    if ($LASTEXITCODE -ne 0) { throw 'Opening release build failed' }
    $version = (Get-Content gradle.properties | Select-String '^mod_version=(.*)$').Matches[0].Groups[1].Value.Trim()
    $hash = (Get-FileHash -LiteralPath "build/libs/the_ancient_souls-$version.jar" -Algorithm SHA256).Hash
    $root = (New-Item -ItemType Directory -Path "build/opening-checks/$(Get-Date -Format yyyyMMdd-HHmmss-fff)").FullName
    $output = Join-Path $root 'attempts.csv'
    Write-Output "Opening results: $output"
    $failed = 0
    $modes = @{ mining='miningOpening'; hunting='huntingOpening'; exploration='ruinOpening' }
    foreach ($run in 1..$Runs) {
        foreach ($number in ($Seed | Select-Object -Unique)) {
            foreach ($pathName in ($Route.ToLowerInvariant() | Select-Object -Unique)) {
                $log = Join-Path $root "$number-$pathName-$run.log"
                $options = @('-PverifySave=opening',"-PseedNumber=$number","-P$($modes[$pathName])")
                if ($Sample) { $options += '-PopeningSample' }
                if ($Cautious) { $options += '-PcautiousOpening' }
                if ($SurfaceWater) { $options += '-PsurfaceWater' }
                $bearing = $null
                $kits = $false
                if ($pathName -eq 'mining') {
                    $bearing = if ($DigDirection -ne 'auto') { $DigDirection.ToLowerInvariant() }
                               elseif ($number -in 9,55) { 'west' } else { 'north' }
                    $options += "-PdigDirection=$bearing"
                    $kits = $FieldRepair -eq 'on' -or ($FieldRepair -eq 'auto' -and $number -eq 55)
                    if ($kits) { $options += '-PfieldRepair' }
                }
                Write-Output "Opening $number $pathName ($run/$Runs)"
                & .\gradlew.bat @flags @options runClient 2>&1 | Tee-Object -FilePath $log |
                    Where-Object { $_ -match '^(TAS_OPEN_(SPAWN|STAGE|OK|SEVERE|DEATH|FAILED) |BUILD |FAILURE:)' }
                $code = $LASTEXITCODE
                $lines = Get-Content -LiteralPath $log
                if ($lines -match 'OpenAL initialized|Background test window or cursor state changed' -or
                    !($lines -match '^TAS_AUDIO_MUTED playback_device=disabled$') -or
                    !($lines -match '^TAS_BACKGROUND_CREATED visible=0 focused=0 cursor=normal$')) {
                    throw "Cannot verify hidden muted client. See $log"
                }
                $last = $lines -match '^TAS_OPEN_MEASURE ' | Select-Object -Last 1
                $data = if ($last) { ($last -replace '^TAS_OPEN_MEASURE ','') | ConvertFrom-Json -AsHashtable } else { @{} }
                $status = Test-OpeningEvidence $lines $data $code $pathName $number
                if ($status -ne 'passed') { $failed++ }
                $row = [ordered]@{ run=$run; seed=$number; route=$pathName; status=$status; requested_direction=$bearing; field_repair=$kits; cautious=[bool]$Cautious; surface_water=[bool]$SurfaceWater }
                foreach ($key in 'climate','biome','spawn','early_bandage_tick','table_tick','axe_tick','pick_tick','bandage_tick','fire_tick',
                        'water_tick','bed_tick','set_bed_tick','first_severe_tick','furnace_start_tick','ingots_tick','blade_tick',
                        'sword_tick','metal','stone_spent','sticks_spent','fiber_spent','logs_spent','furnace_stone_spent',
                        'charcoal_spent','bandages_spent','patches_spent','shells_spent','ore_spent','start_water','start_food',
                        'water','food','last_stage','last_tick','blade_item','manual_axes','manual_picks','manual_swords',
                        'source_tick','water_verified_tick','season','base_temperature','distance','last_pos','village_chunks_checked',
                        'village_loaded_box_distance','spawn_village_poi','village_poi_seen') { $row[$key] = $data[$key] }
                $row.failure = $lines -match '^TAS_OPEN_(DEATH|FAILED) ' | Select-Object -First 1
                $row.version = $version
                $row.sha256 = $hash
                $row.log = Split-Path -Leaf $log
                [pscustomobject]$row | Export-Csv -LiteralPath $output -Append -Encoding utf8
                Write-Output "$number $pathName $status"
            }
        }
    }
    if ($failed) { throw "$failed incomplete opening attempts. All results retained in $output" }
} finally {
    Pop-Location
}
