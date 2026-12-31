#requires -Version 7.0
[CmdletBinding()]
param([switch]$Offline, [switch]$From020, [switch]$From032, [switch]$From041)

$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    $flags = @('--console=plain')
    if ($Offline) { $flags += '--offline' }
    & .\gradlew.bat @flags build
    if ($LASTEXITCODE -ne 0) { throw 'Release build failed' }
    $root = New-Item -ItemType Directory -Force -Path build/save-check
    if ([int]$From020.IsPresent + [int]$From032.IsPresent + [int]$From041.IsPresent -gt 1) { throw 'Select one previous version' }
    if ($From041 -and !(Test-Path -LiteralPath dist/the_ancient_souls-0.4.1.jar)) { throw "Missing dist/the_ancient_souls-0.4.1.jar" }
    if ($From032 -and !(Test-Path -LiteralPath dist/the_ancient_souls-0.3.2.jar)) { throw "Missing dist/the_ancient_souls-0.3.2.jar" }
    if ($From020 -and !(Test-Path -LiteralPath dist/the_ancient_souls-0.2.0.jar)) { throw "Missing dist/the_ancient_souls-0.2.0.jar" }
    foreach ($step in 'seed','adopt','recover','audit','ledger') {
        $log = Join-Path $root.FullName "$step.log"
        $extra = @()
        if ($From020 -and $step -eq "adopt") { $extra += "-Pfrom020" }
        if ($From032 -and $step -eq "adopt") { $extra += "-Pfrom032" }
        if ($From041 -and $step -eq "adopt") { $extra += "-Pfrom041" }
        & .\gradlew.bat @flags "-PverifySave=$step" @extra runClient 2>&1 | Tee-Object -FilePath $log
        if ($LASTEXITCODE -ne 0 -or
            !(Select-String -LiteralPath $log -SimpleMatch "TAS_CHECK_OK $step clean shutdown" -Quiet)) {
            throw "Failed at $step. See $log"
        }
    }
    Write-Output 'All five stages passed. Screenshots are in build/save-check/screenshots.'
} finally {
    Pop-Location
}
