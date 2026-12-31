#requires -Version 7.0
# JEI is a compile-time dependency and an opt-in client mod. Never bundle it.
$ErrorActionPreference='Stop'
$root = Split-Path -Parent $PSScriptRoot
$entries = Get-Content -LiteralPath (Join-Path $root 'gradle/jei.json') -Raw | ConvertFrom-Json
$folder = Join-Path $root '.gradle/tas-jei'
New-Item -ItemType Directory -Path $folder -Force | Out-Null
foreach ($entry in $entries) {
    $file = Join-Path $folder $entry.name
    if (!(Test-Path -LiteralPath $file) -or (Get-FileHash -LiteralPath $file -Algorithm SHA512).Hash -ne $entry.sha512) {
        $part = "$file.part"
        Invoke-WebRequest -Uri $entry.url -OutFile $part -TimeoutSec 60 -Headers @{'User-Agent'='AncientSouls-Dev/0.4'}
        if ((Get-FileHash -LiteralPath $part -Algorithm SHA512).Hash -ne $entry.sha512) {throw 'JEI checksum mismatch'}
        Move-Item -LiteralPath $part -Destination $file -Force
    }
    Write-Output "Verified $file"
}
