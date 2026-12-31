#requires -Version 7.2
# Dot-source only. The caller verifies the mod identity and selects the release JAR.

function Assert-TasReleaseFile {
    param([string]$Path)
    if (![IO.Path]::IsPathFullyQualified($Path) -or ![IO.File]::Exists($Path) -or
        ([IO.File]::GetAttributes($Path) -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Expected an absolute path to a regular release input: $Path"
    }
}

function Read-TasReleaseLicenses {
    param([string]$ProjectRoot, [string]$JarPath)
    $ErrorActionPreference = 'Stop'
    Assert-TasReleaseFile $JarPath
    $archive = [IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        foreach ($name in 'LICENSE.txt','TEMPLATE_LICENSE.txt') {
            $source = if ($name -ceq 'LICENSE.txt') { 'LICENSE' } else { $name }
            $path = [IO.Path]::Combine($ProjectRoot, $source)
            Assert-TasReleaseFile $path
            $expected = [IO.File]::ReadAllBytes($path)
            $text = [Text.UTF8Encoding]::new($false, $true).GetString($expected).TrimStart([char]0xFEFF)
            if ([string]::IsNullOrWhiteSpace($text) -or $text.Contains([char]0)) {
                throw "Missing license text in $source"
            }
            $key = "META-INF/$name"
            $entry = $null
            foreach ($candidate in $archive.Entries) {
                if (!$candidate.FullName.Replace('\','/').Equals($key, [StringComparison]::OrdinalIgnoreCase)) { continue }
                if ($null -ne $entry -or !$candidate.FullName.Equals($key, [StringComparison]::Ordinal)) {
                    throw "Duplicate or non-canonical license entry: $key"
                }
                $entry = $candidate
            }
            if ($null -eq $entry -or $entry.Length -ne $expected.Length) {
                throw "Missing or mismatched license entry: $key"
            }
            $stream = $entry.Open()
            try {
                $actual = [byte[]]::new($expected.Length)
                for ($offset = 0; $offset -lt $actual.Length; $offset += $read) {
                    $read = $stream.Read($actual, $offset, $actual.Length - $offset)
                    if (!$read) { throw "Truncated license entry: $key" }
                }
                if ($stream.ReadByte() -ne -1 -or
                    ![Collections.StructuralComparisons]::StructuralEqualityComparer.Equals($actual, $expected)) {
                    throw "JAR license differs from $source"
                }
            } finally { $stream.Dispose() }
            if ($name -ceq 'LICENSE.txt') { $license = $expected }
        }
        # Use these exact bytes as the attachment, without reopening or normalizing the text.
        return ,$license
    } finally { $archive.Dispose() }
}

function Assert-ReleaseLicenses {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ProjectRoot,
        [Parameter(Mandatory)][string]$JarPath
    )
    $null = Read-TasReleaseLicenses $ProjectRoot $JarPath
}

function New-TasReleaseFile {
    param([string]$Path, [byte[]]$Bytes)
    $file = [IO.File]::Open($Path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try { $file.Write($Bytes, 0, $Bytes.Length) } finally { $file.Dispose() }
}

function ConvertTo-TasReleaseNotes {
    param([string]$Body, [string]$Version, [string]$JarName, [string]$JarSha256)
    $repo = 'https://github.com/fuyumiyahorou/the-ancient-souls'
    $blob = "$repo/blob/v$Version/"
    $download = "$repo/releases/download/v$Version"
    $summary = "[SHA256SUMS.txt]($download/SHA256SUMS.txt)"
    # Replace only the standalone distribution footer. Never reattribute a historical test to a rebuilt JAR.
    $footer = '文件名为 `' + $JarName + '`，SHA-256 为 '
    $pattern = '(?m)^' + [regex]::Escape($footer) + '`([0-9a-fA-F]{64})`。\z'
    $body = $Body.TrimEnd()
    $match = [regex]::Match($body, $pattern)
    if ($match.Success -and $match.Groups[1].Value -ine $JarSha256) {
        $body = $body.Substring(0, $match.Index) + '文件名为 `' + $JarName + '`。'
    }
    foreach ($digest in [regex]::Matches($body, '(?i)(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])')) {
        if ($digest.Value -ine $JarSha256) {
            throw 'Release notes contain a different SHA-256. Review the historical verification text before publishing.'
        }
    }
    # Resolve links from docs/ at the tag, including ../README.md#chapter and reference-style links.
    $links = '(?m)(?<start>\]\([ \t]*|^[ \t]{0,3}\[[^\]\r\n]+\]:[ \t]*)(?<href><[^>\r\n]+>|[^)\s<>]+)'
    $body = [regex]::Replace($body, $links, [Text.RegularExpressions.MatchEvaluator]{
        param($match)
        $target = $match.Groups['href'].Value.Trim('<','>')
        if ($target -match '^(?:https?://|mailto:|#|//)') { return $match.Value }
        if ($target -match '^[a-z][a-z0-9+.-]*:' -or $target.Contains('\')) { throw 'Unsupported release note link.' }
        $base = if ($target.StartsWith('/')) { $blob } else { "${blob}docs/" }
        $url = [uri]::new([uri]$base, $target.TrimStart('/')).AbsoluteUri
        if (!$url.StartsWith($blob, [StringComparison]::Ordinal)) { throw 'Release note link points outside the tagged project.' }
        return $match.Groups['start'].Value + $url
    })
    return @"
$body

## 下载与许可

本次发布的文件校验值见 $summary。源代码和文档见 [v$Version 版本仓库]($repo/tree/v$Version)。

《远古之魂》各相关权利人保留所有权利（All Rights Reserved）。下载、使用和整合包收录请遵守[有限使用许可]($download/LICENSE.txt)。原始模板适用[模板许可](${blob}TEMPLATE_LICENSE.txt)。

本模组为非官方 Minecraft 项目，未经 Mojang 或 Microsoft 批准，与二者无关联。

"@
}

function New-ReleaseAssets {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ProjectRoot,
        [Parameter(Mandatory)][ValidatePattern('\A[0-9]+\.[0-9]+\.[0-9]+\z')][string]$Version,
        [Parameter(Mandatory)][string]$JarPath,
        [Parameter(Mandatory)][string]$Destination
    )
    $ErrorActionPreference = 'Stop'
    Set-StrictMode -Version Latest
    if (![IO.Path]::IsPathFullyQualified($ProjectRoot)) { throw 'ProjectRoot must be an absolute path.' }
    $root = [IO.Path]::GetFullPath($ProjectRoot)
    $stage = [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetFullPath($Destination, $PWD.ProviderPath))
    if ([IO.Directory]::Exists($stage) -and
        (([IO.File]::GetAttributes($stage) -band [IO.FileAttributes]::ReparsePoint) -or
         [IO.Directory]::GetFileSystemEntries($stage).Length)) {
        throw 'Release staging directory must be empty and must not be a link.'
    }
    $jarName = "the_ancient_souls-$Version.jar"
    if (![IO.Path]::GetFileName($JarPath).Equals($jarName, [StringComparison]::Ordinal)) {
        throw "Expected release filename: $jarName"
    }
    Assert-TasReleaseFile $JarPath
    $hash = (Get-FileHash -LiteralPath $JarPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $license = Read-TasReleaseLicenses $root $JarPath
    $docs = [IO.Path]::Combine($root, 'docs')
    if ([IO.File]::GetAttributes($docs) -band [IO.FileAttributes]::ReparsePoint) { throw 'Linked docs directory.' }
    $release = [IO.Path]::Combine($docs, "RELEASE-$Version.md")
    $manual = [IO.Path]::Combine($docs, "MATERIALS-$Version.md")
    Assert-TasReleaseFile $release
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    $body = [IO.File]::ReadAllText($release, $utf8)
    if ([string]::IsNullOrWhiteSpace($body)) { throw 'Release notes are empty.' }
    $notes = ConvertTo-TasReleaseNotes $body $Version $jarName $hash
    $includeManual = [IO.File]::Exists($manual)
    if ($includeManual) { Assert-TasReleaseFile $manual }

    # Never gather files with wildcards. All target names are fixed and all writes are create-only.
    $assets = [IO.Path]::Combine($stage, 'assets')
    $null = [IO.Directory]::CreateDirectory($assets)
    $jar = [IO.Path]::Combine($assets, $jarName)
    $terms = [IO.Path]::Combine($assets, 'LICENSE.txt')
    $checksums = [IO.Path]::Combine($assets, 'SHA256SUMS.txt')
    $notesPath = [IO.Path]::Combine($stage, 'notes.md')
    [IO.File]::Copy($JarPath, $jar, $false)
    New-TasReleaseFile $terms $license
    $paths = @($jar, $terms)
    if ($includeManual) {
        $guide = [IO.Path]::Combine($assets, "MATERIALS-$Version.md")
        [IO.File]::Copy($manual, $guide, $false)
        $paths += $guide
    }
    $lines = foreach ($path in $paths) {
        $sha = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($path -ceq $jar -and $sha -cne $hash) { throw 'Release JAR changed during staging.' }
        "$sha  $([IO.Path]::GetFileName($path))"
    }
    New-TasReleaseFile $checksums $utf8.GetBytes(($lines -join "`n") + "`n")
    New-TasReleaseFile $notesPath $utf8.GetBytes($notes)
    [pscustomobject]@{
        Destination = $stage
        AssetsPath = $assets
        NotesPath = $notesPath
        JarPath = $jar
        JarSha256 = $hash
        ChecksumsPath = $checksums
        AssetPaths = $paths + $checksums
    }
}
