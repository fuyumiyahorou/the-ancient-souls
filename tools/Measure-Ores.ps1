#requires -Version 7.0
<#
.SYNOPSIS
Compare natural ore counts in fresh default-preset worlds. Runs offline with hidden, muted clients.
.DESCRIPTION
One local patch per overworld stratum and seed, sixteen distinct chunks per patch.
Each column includes both stone and deepslate variants. The narrow bands refer to the
ore block's Y, not its placement origin. Differences include all effects of the mod.
Nether and End each have one negative-control chunk. An empty sample is not proof of absence.
No loaded worlds are edited. The client creates disposable saves in build/save-check.
.EXAMPLE
.\tools\Measure-Ores.ps1 -Seeds 77113,24,17
.EXAMPLE
.\tools\Measure-Ores.ps1 -Seeds 77113 -ParseOnly
#>
[CmdletBinding()]
param(
    [Alias('Seed')][long[]]$Seeds = @(77113,24,17),
    [switch]$ParseOnly,
    [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
if (!$Seeds.Count -or @($Seeds | Sort-Object -Unique).Count -ne $Seeds.Count) {
    throw 'Supply at least one seed and no duplicates.'
}
$header = ('profile,seed,dimension,zone,cx,cz,probe_y,biome,min_y,max_y,copper,iron,copper_16_96,iron_80_192,' +
    'tin,tin_min,tin_max,tin_y_out,tin_biome_out,tin_unexplained,' +
    'frost,frost_min,frost_max,frost_y_out,frost_biome_out,frost_unexplained').Split(',')
$zones = [ordered]@{PLAIN=16; CANYON=16; HIGHLAND=16; SNOW=16; NETHER=1; END=1}
$metrics = 'copper','iron','copper_16_96','iron_80_192'
$details = 'tin','tin_y_out','tin_biome_out','tin_unexplained','frost','frost_y_out','frost_biome_out','frost_unexplained'

function Read-OreProfile([string]$Path, [string]$Mode, [long]$WorldSeed) {
    $lines = (Get-Content -LiteralPath $Path -Encoding utf8) -replace '^\[.+?\] \[.+?\] \[STDOUT/\]: \[[^\]]+\]: (?=TAS_)',''
    foreach ($marker in 'TAS_BACKGROUND_CREATED visible=0 focused=0 cursor=normal',
                        'TAS_AUDIO_MUTED playback_device=disabled',
                        'TAS_BACKGROUND_CLOSED visible=0 focused=0 cursor=normal',
                        "TAS_ORE_DONE $Mode $WorldSeed 66","TAS_CHECK_OK $Mode clean shutdown") {
        if (@($lines -ceq $marker).Count -ne 1) { throw "Incomplete $Path (expected one '$marker')" }
    }
    if ($lines -match 'OpenAL initialized|TAS_CHECK_FAIL|^BUILD FAILED' -or
        $lines -match '^TAS_BACKGROUND_(CREATED|CLOSED) (?!visible=0 focused=0 cursor=normal$)' -or
        !($lines -match '^BUILD SUCCESSFUL')) { throw "Invalid client status in $Path" }
    $versions = @($lines -cmatch '^TAS_CHECK_JAR ')
    if (($Mode -eq 'orebase' -and $versions.Count) -or
        ($Mode -eq 'ores' -and ($versions.Count -ne 1 -or $versions[0] -cnotmatch '^TAS_CHECK_JAR ores \S+$'))) {
        throw "Unexpected gameplay JAR in $Path"
    }
    $version = if ($Mode -eq 'ores') { $versions[0].Split(' ')[2] } else { 'none' }
    $raw = @($lines -cmatch '^TAS_ORE ' | ForEach-Object { $_.Substring(8) })
    if ($raw.Count -ne 66 -or ($raw | Where-Object { $_.Split(',').Count -ne $header.Count })) {
        throw "Missing or malformed ore samples in $Path"
    }
    $rows = @($raw | ConvertFrom-Csv -Header $header)
    $used = @{}
    foreach ($r in $rows) {
        $key = "$($r.dimension)/$($r.cx)/$($r.cz)"
        if ($used.ContainsKey($key) -or $r.profile -cne $Mode -or $r.seed -cne [string]$WorldSeed -or
            $r.cx -notmatch '^-?\d+$' -or $r.cz -notmatch '^-?\d+$' -or $r.biome -notmatch '^minecraft:[a-z_]+$') {
            throw "Invalid or duplicate sample $Path $key"
        }
        $used[$key] = $true
        $range = switch ($r.zone) {
            'PLAIN'    { 'minecraft:overworld/-64/319/56' }
            'CANYON'   { 'minecraft:overworld/-64/319/56' }
            'HIGHLAND' { 'minecraft:overworld/-64/319/112' }
            'SNOW'     { 'minecraft:overworld/-64/319/112' }
            'NETHER'   { 'minecraft:the_nether/0/255/64' }
            'END'      { 'minecraft:the_end/0/255/64' }
            default    { throw "Unknown zone $($r.zone)" }
        }
        if ("$($r.dimension)/$($r.min_y)/$($r.max_y)/$($r.probe_y)" -cne $range) {
            throw "Unexpected scan extent $Path $key"
        }
        foreach ($field in ($metrics + $details)) {
            if ($r.$field -notmatch '^\d+$' -or [int]$r.$field -gt 98304) { throw "Invalid $field in $Path $key" }
            $r.$field = [int]$r.$field
        }
        if ($r.copper_16_96 -gt $r.copper -or $r.iron_80_192 -gt $r.iron) { throw "Invalid bands $Path $key" }
        foreach ($ore in 'tin','frost') {
            $lo = $r."${ore}_min"
            $hi = $r."${ore}_max"
            if (($r.$ore -eq 0 -and ($lo -or $hi)) -or ($Mode -eq 'orebase' -and $r.$ore) -or
                ($r.$ore -gt 0 -and ($lo -notmatch '^-?\d+$' -or $hi -notmatch '^-?\d+$' -or
                 [int]$lo -lt [int]$r.min_y -or [int]$hi -gt [int]$r.max_y -or [int]$lo -gt [int]$hi))) {
                throw "Invalid $ore extent in $Path $key"
            }
            foreach ($suffix in 'y_out','biome_out','unexplained') {
                if ($r."${ore}_$suffix" -gt $r.$ore) { throw "Invalid $ore boundary count $Path $key" }
            }
        }
        $r | Add-Member -NotePropertyName release -NotePropertyValue $version
    }
    foreach ($zone in $zones.Keys) {
        if (@($rows | Where-Object zone -CEQ $zone).Count -ne $zones[$zone]) { throw "Missing $zone rows in $Path" }
    }
    return $rows
}

function Get-OreTotals([object[]]$Samples, [string]$Name) {
    return [long]($Samples | Measure-Object -Property $Name -Sum).Sum
}

# Can run from the staging directory or from tools/ after integration.
$project = Split-Path -Parent $PSScriptRoot
if ((Split-Path -Leaf $project) -eq 'build') { $project = Split-Path -Parent $project }
Push-Location -LiteralPath $project
try {
    $out = Join-Path $project 'build/save-check/ores'
    if (!$ParseOnly) {
        New-Item -ItemType Directory -Force -Path $out | Out-Null
        if (!$SkipBuild) {
            & .\gradlew.bat --offline --console=plain build prepareClientRun
            if ($LASTEXITCODE -ne 0) { throw 'Offline release build failed' }
        }
    }
    $all = [System.Collections.Generic.List[object]]::new()
    $pairs = foreach ($worldSeed in $Seeds) {
        $profiles = @{}
        foreach ($mode in 'orebase','ores') {
            $log = Join-Path $out "$mode-$worldSeed.log"
            if (!$ParseOnly) {
                Write-Host "Measuring $mode seed $worldSeed"
                & .\gradlew.bat --offline --console=plain "-PverifySave=$mode" "-PseedNumber=$worldSeed" runClient 2>&1 |
                    Tee-Object -FilePath $log | Where-Object { $_ -match '^(TAS_ORE_ZONE |TAS_ORE_DONE |BUILD |FAILURE:)' } |
                    ForEach-Object { Write-Host $_ }
                if ($LASTEXITCODE -ne 0) { throw "Client failed, see $log" }
            }
            $profiles[$mode] = @(Read-OreProfile $log $mode $worldSeed)
            $all.AddRange($profiles[$mode])
        }
        $control = @{}
        foreach ($r in $profiles.orebase) { $control["$($r.dimension)/$($r.cx)/$($r.cz)"] = $r }
        foreach ($r in $profiles.ores) {
            $key = "$($r.dimension)/$($r.cx)/$($r.cz)"
            $a = $control[$key]
            if (!$a -or $r.biome -cne $a.biome -or $r.zone -cne $a.zone) { throw "Unpaired seed $worldSeed $key" }
            $pair = [ordered]@{seed=$worldSeed; zone=$r.zone; dimension=$r.dimension; cx=$r.cx; cz=$r.cz; biome=$r.biome}
            foreach ($field in $metrics) {
                $pair["base_$field"] = $a.$field
                $pair["mod_$field"] = $r.$field
                $pair["delta_$field"] = $r.$field - $a.$field
            }
            foreach ($field in $details) { $pair[$field] = $r.$field }
            [pscustomobject]$pair
        }
    }
    if (@($all | Where-Object profile -EQ 'ores' | Select-Object -ExpandProperty release -Unique).Count -ne 1) {
        throw 'Mixed gameplay versions in selected logs'
    }
    $summary = foreach ($group in @($Seeds) + @('all')) {
        foreach ($zone in $zones.Keys) {
            $set = @($pairs | Where-Object { $_.zone -eq $zone -and ('all' -eq $group -or $_.seed -eq $group) })
            $row = [ordered]@{seed=$group; zone=$zone; chunks=$set.Count}
            foreach ($field in $metrics) {
                foreach ($prefix in 'base','mod','delta') {
                    $name = "${prefix}_$field"
                    $row[$name] = Get-OreTotals $set $name
                }
                $row["delta_${field}_per_chunk"] = [Math]::Round($row["delta_$field"] / $set.Count, 3)
            }
            foreach ($field in $details) { $row[$field] = Get-OreTotals $set $field }
            foreach ($ore in 'tin','frost') {
                $present = @($all | Where-Object { $_.profile -eq 'ores' -and $_.zone -eq $zone -and
                    ('all' -eq $group -or $_.seed -eq [string]$group) -and $_.$ore -gt 0 })
                $row["${ore}_chunks"] = $present.Count
                $row["${ore}_min"] = if ($present.Count) {
                    ($present | ForEach-Object { [int]$_."${ore}_min" } | Measure-Object -Minimum).Minimum
                }
                $row["${ore}_max"] = if ($present.Count) {
                    ($present | ForEach-Object { [int]$_."${ore}_max" } | Measure-Object -Maximum).Maximum
                }
            }
            [pscustomobject]$row
        }
    }
    $all | Export-Csv (Join-Path $out 'samples.csv') -NoTypeInformation -Encoding utf8
    $pairs | Export-Csv (Join-Path $out 'pairs.csv') -NoTypeInformation -Encoding utf8
    $summary | Export-Csv (Join-Path $out 'summary.csv') -NoTypeInformation -Encoding utf8
    $summary | Format-Table seed,zone,chunks,delta_copper_16_96,delta_iron_80_192,tin,frost,tin_unexplained,frost_unexplained
    Write-Host "Paired ore results in $out"
    foreach ($ore in 'tin','frost') {
        if (!(Get-OreTotals $pairs $ore)) { Write-Warning "No $ore observed in this finite sample." }
    }
    if ($pairs | Where-Object { $_.tin_unexplained -or $_.frost_unexplained }) {
        throw 'Rare ore outside all plausible placement bounds. Inspect TAS_ORE_EDGE in source logs.'
    }
} finally {
    Pop-Location
}
