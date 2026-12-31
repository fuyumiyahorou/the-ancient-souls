#requires -Version 7.0
[CmdletBinding()]
param(
    [switch]$Offline,
    [switch]$All,
    # Repeat the same command with -Resume to replay successful logs and launch only missing jobs.
    [switch]$Resume,
    # Each run is a fresh JVM and a fresh world, with all three fixed tombs in the same order.
    [ValidateRange(1,10)][int]$Runs = 1,
    # After the last return, wait 15 seconds and take one heap sample per second without forcing GC.
    [ValidateRange(0,3600)][int]$SoakSeconds = 0,
    [ValidateSet('baseline','tas','ferritecore','lithium','embeddium','sodium','modernfix',
        'immediatelyfast','entityculling','moreculling','ferritecore+lithium+embeddium')]
    [string[]]$Profile
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/RouteSamples.ps1"
if ($All -and $Profile) { throw 'Use -All or -Profile separately.' }
$matrix = if ($Profile) { $Profile.ToLowerInvariant() | Select-Object -Unique } else {
    'baseline','tas','ferritecore','lithium','embeddium'
    if ($All) { 'sodium','modernfix','immediatelyfast','entityculling','moreculling' }
    'ferritecore+lithium+embeddium'
}
function Get-RouteInputs {
    $version = (Get-Content -LiteralPath gradle.properties -Raw | ConvertFrom-StringData).mod_version
    $files = @("build/libs/the_ancient_souls-$version.jar",'gradle/optimizers.json','build.gradle','gradle.properties',
        'tools/Measure-Route.ps1','tools/RouteSamples.ps1')
    $files += (Get-ChildItem src/saveCheck -File -Recurse | Sort-Object FullName).FullName
    (Get-FileHash -LiteralPath $files -Algorithm SHA256).Hash -join ','
}

function Save-RouteCheckpoint($State, $Path) {
    $State | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath "$Path.tmp" -Encoding utf8
    [IO.File]::Move("$Path.tmp", $Path, $true)
}

$originalSoak = $env:TAS_BENCH_SOAK_SECONDS
Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    $flags = @('--console=plain')
    if ($Offline) { $flags += '--offline' }
    & .\gradlew.bat @flags build prepareClientRun
    if ($LASTEXITCODE -ne 0) { throw 'Release build failed' }
    $root = New-Item -ItemType Directory -Force -Path build/save-check
    $stem = if ($Profile) { 'routes-selected' } else { 'routes' }
    $output = Join-Path $root.FullName "$stem.csv"
    $soakOutput = Join-Path $root.FullName "$stem-soak.csv"
    $summary = Join-Path $root.FullName "$stem-summary.csv"
    $logs = New-Item -ItemType Directory -Force -Path (Join-Path $root.FullName "$stem-logs")
    $checkpoint = Join-Path $logs.FullName 'checkpoint.json'
    $inputs = Get-RouteInputs
    $plan = "$($matrix -join ',')/$Runs/$SoakSeconds"
    if ($Resume) {
        $state = Get-Content -LiteralPath $checkpoint -Raw | ConvertFrom-Json -AsHashtable
        if ($state.plan -cne $plan -or $state.inputs -cne $inputs) {
            throw 'Benchmark plan, release or harness changed. Run without -Resume to start a new series.'
        }
    } else {
        $state = @{plan=$plan; inputs=$inputs; accepted=@{}}
        Save-RouteCheckpoint $state $checkpoint
    }
    # Reconstruct both CSVs from validated logs, even after interruption in the middle of a CSV write.
    Set-Content -LiteralPath $output -Encoding utf8 -Value $routeHeader
    if (Test-Path -LiteralPath $summary) { Clear-Content -LiteralPath $summary }
    $env:TAS_BENCH_SOAK_SECONDS = [string]$SoakSeconds
    if ($SoakSeconds) {
        Set-Content -LiteralPath $soakOutput -Encoding utf8 -Value 'profile,sample,elapsed_ms,heap_mib,committed_mib,gc_count,gc_ms,run'
    }
    $failed = @()
    $jobs = foreach ($run in 1..$Runs) {
        foreach ($name in $matrix) { [pscustomobject]@{Id=$name; Run=$run} }
    }
    foreach ($job in $jobs) {
        $id = $job.Id
        $run = $job.Run
        $mode = if ($id -eq 'baseline') { 'baseline' } else { 'bench' }
        $extra = @()
        if ($id -notin 'tas','baseline') { $extra += "-Poptimizers=$($id.Replace('+',','))" }
        $key = "$id-$run"
        $log = Join-Path $logs.FullName "$key.log"
        $replay = $state.accepted[$key] -and (Test-Path -LiteralPath $log) -and
            (Get-FileHash -LiteralPath $log).Hash -eq $state.accepted[$key]
        if ($replay) {
            Write-Output "Revalidating $id ($run/$Runs)"
            $exitCode = 0
        } else {
            Write-Output "Measuring $id ($run/$Runs)"
            if ($Resume -and (Test-Path -LiteralPath $log)) {
                Copy-Item -LiteralPath $log -Destination "$log.$([DateTime]::UtcNow.Ticks).rejected"
            }
            & .\gradlew.bat @flags "-PverifySave=$mode" @extra runClient 2>&1 | Tee-Object -FilePath $log |
                Where-Object { $_ -match '^(TAS_|BUILD |FAILURE:)' }
            $exitCode = $LASTEXITCODE
            if ((Get-RouteInputs) -cne $inputs) { throw 'Benchmark inputs changed during measurement.' }
        }
        # ModernFix redirects System.out.println through the normal FML stdout logger.
        $lines = (Get-Content -LiteralPath $log) -replace '^\[.+?\] \[.+?\] \[STDOUT/\]: \[[^\]]+\]: (?=TAS_)',''
        $window = @($lines -match '^TAS_BACKGROUND_(CREATED|CLOSED)')
        if ($lines -match 'OpenAL initialized' -or $window -notmatch ' visible=0 focused=0 cursor=normal$') {
            throw "Unsafe client setting in $log"
        }
        $samples = @($lines -match '^TAS_ROUTE ' | ForEach-Object { "$($_.Substring(10)),$run" })
        $soak = @($lines -match '^TAS_SOAK ' | ForEach-Object { $_.Substring(9) })
        $valid = $soak.Count -eq $SoakSeconds
        try { Assert-RouteSamples $samples $id $run }
        catch { Write-Warning $_; $valid = $false }
        $elapsed = 0
        for ($j=0; $valid -and $j -lt $SoakSeconds; $j++) {
            $row = $soak[$j].Split(',')
            $valid = $row.Count -eq 7 -and $row[0] -ceq $id -and [int]$row[1] -eq ($j + 1) -and
                [long]$row[2] -ge ($elapsed + 1000) -and [long]$row[3] -gt 0 -and [long]$row[4] -ge [long]$row[3]
            if ($valid) { $elapsed = [long]$row[2] }
        }
        $natural = ($id -ne 'baseline').ToString().ToLowerInvariant()
        $escaped = [regex]::Escape($id)
        $sites = @($lines -match "^TAS_BENCH_SITE $escaped .*natural=$natural$")
        $fights = @($lines -match '^TAS_BENCH_FIGHT ')
        foreach ($round in 1..3) {
            if ($fights[$round-1] -notmatch "^TAS_BENCH_FIGHT $escaped round=$round damaged=[1-9]\d*$") { $valid = $false }
        }
        if ($exitCode -ne 0 -or !$valid -or $window.Count -ne 2 -or
            @($lines -match "^TAS_CHECK_OK $mode clean shutdown$").Count -ne 1 -or
            !($lines -match '^TAS_AUDIO_MUTED playback_device=disabled') -or
            $window[0] -notmatch '^TAS_BACKGROUND_CREATED ' -or $window[1] -notmatch '^TAS_BACKGROUND_CLOSED ' -or
            $sites.Count -ne 3 -or @($sites | Sort-Object -Unique).Count -ne 3 -or $fights.Count -ne 3) {
            $failed += "$id run $run"
            Write-Warning "No results accepted for $id. See $log"
            continue
        }
        if (!$replay) {
            $state.accepted[$key] = (Get-FileHash -LiteralPath $log).Hash
            Save-RouteCheckpoint $state $checkpoint
        }
        $samples | Add-Content -LiteralPath $output -Encoding utf8
        if ($SoakSeconds) {
            $soak | ForEach-Object { "$_,$run" } | Add-Content -LiteralPath $soakOutput -Encoding utf8
            $heap = @($soak | ForEach-Object { [long]$_.Split(',')[3] } | Sort-Object)
            $median = Get-RouteMedian $heap
            $p95 = $heap[[math]::Ceiling($heap.Count * .95)-1]
            Write-Output "Camp heap $id run $run ($SoakSeconds samples) P50 $median MiB, P95 $p95 MiB"
        }
    }
    Write-Output "Wrote $output"
    if ($SoakSeconds) { Write-Output "Wrote $soakOutput" }
    if ($failed.Count) { throw "Profiles failed: $($failed -join ', ')" }
    & "$PSScriptRoot/Summarize-Route.ps1" -Path $output -Runs $Runs | Export-Csv -LiteralPath $summary
    Write-Output "Wrote $summary"
} finally {
    $env:TAS_BENCH_SOAK_SECONDS = $originalSoak
    Pop-Location
}
