#requires -Version 7.2
# Offline checks only. Accepts an already built JAR and creates disposable draft assets under build/.
[CmdletBinding()]
param([string]$JarPath)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/mod_artifact.ps1"
. "$PSScriptRoot/release_assets.ps1"
$root = Split-Path -Parent $PSScriptRoot
$project = Get-ModProject -ProjectRoot $root
if (!$JarPath) { $JarPath = $project.ArtifactPath }
$JarPath = (Resolve-Path -LiteralPath $JarPath).Path
Assert-ModReleaseIdentity $project $JarPath
$temp = Join-Path $root ('build/release_checks/' + [guid]::NewGuid().ToString('N'))
$stage = New-ReleaseAssets $root $project.Version $JarPath (Join-Path $temp 'stage')
$terms = Join-Path $stage.AssetsPath 'LICENSE.txt'
if ((Get-FileHash -LiteralPath $terms).Hash -ne (Get-FileHash -LiteralPath "$root/LICENSE").Hash) {
    throw 'Wrong license attachment.'
}
$body = [IO.File]::ReadAllText($stage.NotesPath)
if (!$body.Contains("/releases/download/v$($project.Version)/LICENSE.txt") -or !$body.Contains('All Rights Reserved')) {
    throw 'Missing license reference.'
}
$lines = [IO.File]::ReadAllLines($stage.ChecksumsPath)
if ($lines.Count -ne $stage.AssetPaths.Count - 1) { throw 'Invalid checksum count.' }
foreach ($file in $stage.AssetPaths) {
    if ($file -eq $stage.ChecksumsPath) { continue }
    $expected = (Get-FileHash -LiteralPath $file).Hash.ToLowerInvariant() + '  ' + [IO.Path]::GetFileName($file)
    if ($expected -cnotin $lines) { throw "Missing checksum for $file" }
}
# Each fixture contains a single intentional defect. Confirm the actual validator rejects it.
foreach ($case in 'missing','duplicate','altered','wrongCase','noTemplate') {
    $test = Join-Path $temp "$case.zip"
    $zip = [IO.Compression.ZipFile]::Open($test, 'Create')
    try {
        $key = if ($case -eq 'wrongCase') { 'META-INF/license.txt' } else { 'META-INF/LICENSE.txt' }
        if ($case -ne 'noTemplate') {
            $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$root/TEMPLATE_LICENSE.txt", 'META-INF/TEMPLATE_LICENSE.txt')
        }
        if ($case -ne 'missing') {
            $bytes = [IO.File]::ReadAllBytes($terms)
            if ($case -eq 'altered') { $bytes[0] = $bytes[0] -bxor 1 }
            $stream = $zip.CreateEntry($key).Open()
            try { $stream.Write($bytes) } finally { $stream.Dispose() }
        }
        if ($case -eq 'duplicate') {
            $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $terms, $key)
        }
    } finally { $zip.Dispose() }
    try { Assert-ReleaseLicenses $root $test }
    catch {
        if ($_.Exception.Message -notmatch 'license (entry|differs)') { throw }
        continue
    }
    throw "Accepted invalid license fixture: $case"
}
Write-Output "Verified release identity, license files, attachment, notes, checksums and five invalid cases. $($stage.Destination)"
