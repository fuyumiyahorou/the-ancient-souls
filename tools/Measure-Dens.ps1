#requires -Version 7.0
<#
.SYNOPSIS
Survey generated dens in matched spawn windows, then check a known ridge separately.
.EXAMPLE
.\tools\Measure-Dens.ps1 -Offline
.EXAMPLE
.\tools\Measure-Dens.ps1 -ParseOnly
#>
[CmdletBinding()]
param([switch]$Offline, [switch]$ParseOnly)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    $flags = @('--console=plain')
    if ($Offline) { $flags += '--offline' }
    if (!$ParseOnly) {
        & .\gradlew.bat @flags build prepareClientRun
        if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
    }
    $folder = New-Item -ItemType Directory -Path build/den-survey -Force
    $rows = [Collections.Generic.List[object]]::new()
    foreach ($area in 'default','ranges','ridge') {
        $seeds = if ($area -eq 'ridge') { 77113 } else { 77113,24,55 }
        foreach ($seed in $seeds) {
            $sites = @{}
            foreach ($audit in $false,$true) {
                $phase = if ($audit) { 'reopen' } else { 'first' }
                $log = Join-Path $folder.FullName "$area-$seed-$phase.log"
                if (!$ParseOnly) {
                    $options = @('-PverifySave=dens',"-PseedNumber=$seed")
                    if ($area -eq 'ridge') { $options += '-PdenRidge' }
                    if ($area -eq 'ranges') { $options += '-Pranges' }
                    if ($audit) { $options += '-PfieldAudit' }
                    & .\gradlew.bat @flags @options runClient *> $log
                    if ($LASTEXITCODE -ne 0) { throw "Failed: $log" }
                }
                $lines = Get-Content -LiteralPath $log -Encoding utf8
                foreach ($required in 'TAS_BACKGROUND_CREATED visible=0 focused=0 cursor=normal',
                    'TAS_AUDIO_MUTED playback_device=disabled','TAS_CHECK_OK dens clean shutdown',
                    'TAS_BACKGROUND_CLOSED visible=0 focused=0 cursor=normal','BUILD SUCCESSFUL') {
                    if (!($lines -match [regex]::Escape($required))) { throw "Missing $required in $log" }
                }
                $preset = if ($area -eq 'ranges') { 'GreatRangesGenerator' } else { 'NoiseBasedChunkGenerator' }
                $zone = if ($area -eq 'ridge') { 'ridge' } else { 'spawn' }
                $header = "area=$zone seed=$seed reopen=$($audit.ToString().ToLowerInvariant()) preset=$preset "
                $summary = @($lines -match "TAS_DEN_SUMMARY $header")
                $samples = @($lines -match "TAS_DEN_SAMPLE $header")
                if ($summary.Count -ne 1 -or $summary[0] -notmatch 'cells=81 areaChunks=2916 checkedChunks=(\d+) controls=81 surfaceCandidates=81 deepCandidates=81 ' -or
                    [int]$Matches[1] -ne $samples.Count -or ($audit -and !$summary[0].EndsWith("verifiedOnReopen=$($samples.Count)"))) {
                    throw "Unexpected survey size in $log"
                }
                $found = [Collections.Generic.HashSet[string]]::new()
                $surface = $deep = $controls = 0
                foreach ($line in $samples) {
                    $row = [ordered]@{}
                    foreach ($field in (($line -replace '^.*TAS_DEN_SAMPLE ', '') -split ' ')) {
                        $key,$value = $field -split '=',2
                        if (!$key -or !$value) { throw "Invalid sample: $line" }
                        $row[$key] = $value
                    }
                    $location = "$($row.cx),$($row.cz)"
                    if (!$found.Add($location)) { throw "Duplicate chunk $location in $log" }
                    if ($row.surface -eq 'true') { $surface++ }
                    if ($row.deep -eq 'true') { $deep++ }
                    if ($row.surface -eq 'false' -and $row.deep -eq 'false') { $controls++ }
                    $record = "$($row.surfaceSite)/$($row.deepSite)"
                    if ($audit -and $record -cne $sites[$location]) { throw "Saved site changed at $location in $log" }
                    $sites[$location] = $record
                    # Check exact resident IDs above. Publish only occupancy in the data table.
                    foreach ($label in 'surfaceSite','deepSite') {
                        $row[$label] = $row[$label] -replace ',[a-f0-9-]{36}$',',occupied'
                    }
                    $rows.Add([pscustomobject]$row)
                }
                if ($surface -ne 81 -or $deep -ne 81 -or $controls -ne 81) { throw "Bad strata in $log" }
                Write-Output $summary[0]
            }
        }
    }
    $rows | Export-Csv -LiteralPath (Join-Path $folder.FullName 'samples.csv') -Encoding utf8
} finally {
    Pop-Location
}
