# Fetch pinned NeoForge development dependencies. No launcher directories are touched.
[CmdletBinding()]
param([ValidateSet('ferritecore', 'lithium', 'embeddium', 'sodium', 'modernfix', 'immediatelyfast', 'entityculling', 'moreculling', 'cloth_config')][string[]]$Ids = @('ferritecore', 'lithium', 'embeddium'), [switch]$All)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$cache = Join-Path $root '.gradle/tas-optimizers'
New-Item -ItemType Directory -Path $cache -Force | Out-Null
$manifest = Get-Content -LiteralPath (Join-Path $root 'gradle/optimizers.json') -Raw -Encoding UTF8 | ConvertFrom-Json
if ($All) { $Ids = @($manifest.id) }
foreach ($item in $manifest) {
    if ($item.id -in $Ids -and $item.requires) { $Ids += $item.requires }
}
foreach ($mod in $manifest) {
    if ($mod.id -notin $Ids) { continue }
    if ($mod.name -notmatch '^[a-z0-9.+_-]+\.jar$' -or $mod.url -notlike 'https://cdn.modrinth.com/data/*') {
        throw 'Unexpected project manifest'
    }
    $destination = Join-Path $cache $mod.name
    if (Test-Path -LiteralPath $destination) {
        if ((Get-FileHash -LiteralPath $destination -Algorithm SHA512).Hash -ne $mod.sha512) { throw "Check failed for $destination" }
    } else {
        $temp = Join-Path $cache ([System.IO.Path]::GetRandomFileName())
        try {
            Invoke-WebRequest -Uri $mod.url -OutFile $temp -UseBasicParsing -TimeoutSec 60 -UserAgent 'TheAncientSouls/0.1.0 (local compatibility checks)'
            if ((Get-FileHash -LiteralPath $temp -Algorithm SHA512).Hash -ne $mod.sha512) { throw "Check failed for $($mod.id)" }
            Move-Item -LiteralPath $temp -Destination $destination
        } finally {
            if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
        }
    }
    Write-Output "Verified $destination"
}
