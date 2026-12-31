#requires -Version 7.0
[CmdletBinding()]
param([switch]$Optimized, [switch]$UiEnglish, [switch]$Roads, [switch]$Station, [switch]$Balance, [switch]$Events, [switch]$Cartography, [switch]$Abyss, [ValidateRange(0,500)][int]$DelayMs = 0)
if ([int]$Roads.IsPresent + [int]$Station.IsPresent + [int]$Balance.IsPresent + [int]$Events.IsPresent + [int]$Cartography.IsPresent + [int]$Abyss.IsPresent -gt 1) { throw 'Pick one duo scenario' }
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    $id = [Guid]::NewGuid().ToString('N')
    $session = New-Item -ItemType Directory "build/duo-runs/$id"
    $root = (Get-Location).Path
    $version = ((Get-Content gradle.properties -Encoding utf8 | Where-Object { $_ -match '^mod_version=' }) -split '=')[-1]
    $release = Get-Item -LiteralPath "build/libs/the_ancient_souls-$version.jar"
    # Both clients have to keep their compiled saveCheck classes while other Gradle tasks run.
    foreach ($role in 'host','guest') {
        $client = New-Item -ItemType Directory -Force -Path "build/duo-$role"
        New-Item -ItemType Directory -Force -Path "$client/.gradle","$client/build/libs" | Out-Null
        Copy-Item -LiteralPath gradle,src,tools,art,settings.gradle,build.gradle,gradle.properties -Destination $client -Recurse -Force
        foreach ($cache in '.gradle/tas-jei','.gradle/tas-optimizers') {
            if (Test-Path -LiteralPath $cache) {
                Copy-Item -LiteralPath $cache -Destination "$client/.gradle" -Recurse -Force
            }
        }
        Copy-Item -LiteralPath $release.FullName -Destination "$client/build/libs" -Force
        if ((Get-FileHash -LiteralPath $release.FullName).Hash -ne (Get-FileHash -LiteralPath "$client/build/libs/$($release.Name)").Hash) {
            throw 'Mismatched test artifacts'
        }
    }
    $jobs = @{}
    Write-Output "TAS_DUO_SESSION $id"
    foreach ($role in 'host','guest') {
        $arguments = @('--offline','--console=plain',"-PverifySave=duo$role","-PduoRun=$id")
        $arguments += @('-p',"build/duo-$role")
        if ($Optimized) {
            if ($role -eq 'guest') { $arguments += @('-Pjei','-Poptimizers=ferritecore,lithium,sodium,entityculling') }
            else { $arguments += '-Poptimizers=ferritecore,lithium,embeddium' }
        }
        if ($Balance) { $arguments += '-PduoBalance' }
        if ($Abyss) { $arguments += '-PduoAbyss' }
        if ($Cartography) { $arguments += '-PduoMap' }
        if ($Events) { $arguments += '-PduoEvents' }
        if ($Station) { $arguments += '-PduoStation' }
        if ($Roads) { $arguments += '-PduoRoad' }
        if ($UiEnglish) { $arguments += '-PuiEnglish' }
        if ($DelayMs) { $arguments += "-PduoDelayMs=$DelayMs" }
        $arguments += 'runClient'
        $jobs[$role] = Start-Process -FilePath (Join-Path $root 'gradlew.bat') -ArgumentList $arguments -WorkingDirectory $root -PassThru -WindowStyle Hidden -RedirectStandardOutput "$session/$role.log" -RedirectStandardError "$session/$role.err"
    }
    $end = [DateTime]::UtcNow.AddMinutes(7)
    while (!$jobs.host.HasExited -or !$jobs.guest.HasExited) {
        if ([DateTime]::UtcNow -gt $end) { throw "Timed out waiting for $session" }
        foreach ($role in $jobs.Keys) {
            if ($jobs[$role].HasExited -and $jobs[$role].ExitCode -ne 0 -and !(Test-Path -LiteralPath "$session/failed")) {
                Set-Content -LiteralPath "$session/failed" -Value $role
            }
        }
        Start-Sleep -Milliseconds 500
    }
    $failures = @()
    $hostCheck = if ($Abyss) { 'TAS_DUO_ABYSS_OK' } elseif ($Cartography) { 'TAS_DUO_MAP_OK' } elseif ($Events) { 'TAS_DUO_EVENTS_OK' } elseif ($Station) { 'TAS_STATIONS_OK' } elseif ($Balance) { 'TAS_DUO_BALANCE_OK' } elseif ($Roads) { 'TAS_ROADS_OK' } else { 'TAS_DUO_OK deaths=2' }
    $guestCheck = if ($Cartography) { 'TAS_DUO_JOIN tcp=true session=1' } elseif ($Events) { 'TAS_DUO_JOIN tcp=true session=2' } elseif ($Balance) { 'TAS_DUO_BALANCE login=14 guest=true' } elseif ($Roads) { 'TAS_DUO_JOIN tcp=true session=1' } else { 'TAS_DUO_JOIN tcp=true session=3' }
    foreach ($role in 'host','guest') {
        $jobs[$role].WaitForExit()
        $log = Get-Content -LiteralPath "$session/$role.log" -Raw -Encoding UTF8
        if ($Abyss -and $role -eq 'guest') {
            foreach ($sessionIndex in 1..3) {
                if (!$log.Contains("TAS_DUO_JOIN tcp=true session=$sessionIndex")) { $failures += $role }
            }
        }
        if ($Cartography -and !$log.Contains("TAS_DUO_MAP_CLIENT_OK side=$role ")) { $failures += $role }
        if ($Events -and !$log.Contains("TAS_DUO_EVENT_CLIENT_OK side=$role ")) { $failures += $role }
        Write-Output "[$role]"
        ($log -split "\r?\n") | Where-Object { $_ -match '^TAS_(?:CHECK|ROADS|STATIONS|DUO|BACKGROUND|AUDIO)|BUILD (?:SUCCESSFUL|FAILED)|Found valid mod file (?:ferritecore|lithium|net\.caffeinemc\.sodium|embeddium|entityculling|jei-)' }
        if (($DelayMs -and !$log.Contains("TAS_DUO_DELAY_OK side=$role ")) -or $jobs[$role].ExitCode -ne 0 -or !$log.Contains("TAS_CHECK_OK duo$role clean shutdown") -or !$log.Contains('TAS_AUDIO_MUTED') -or $log.Contains('OpenAL initialized') -or !$log.Contains('TAS_BACKGROUND_CLOSED visible=0 focused=0 cursor=normal') -or ($role -eq 'host' -and !$log.Contains($hostCheck)) -or ($role -eq 'guest' -and !$log.Contains($guestCheck))) {
            $failures += $role
            Get-Content -LiteralPath "$session/$role.err" -Tail 46
            ($log -split "\r?\n") | Where-Object { $_ -match 'Caused by|ERROR|TAS_CHECK_FAIL|FATAL' } | Select-Object -Last 12
        }
    }
    if ($failures.Count) { throw "Failed $failures. See $session" }
    Write-Output "TAS_DUO_VERIFIED optimized=$Optimized english=$UiEnglish roads=$Roads balance=$Balance station=$Station events=$Events cartography=$Cartography abyss=$Abyss oneWayMs=$DelayMs"
} finally {
    Pop-Location
}
