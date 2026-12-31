#requires -Version 7.2
# Dot-source this library. Identity checks read data only; no downloaded classes are loaded.
Set-StrictMode -Version Latest

function Get-ModProject {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ProjectRoot,
        [ValidateNotNullOrEmpty()][string]$TargetNeoForgeVersion
    )

    $ErrorActionPreference = 'Stop'
    if (![IO.Path]::IsPathFullyQualified($ProjectRoot)) { throw 'ProjectRoot must be absolute.' }
    $root = [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetFullPath($ProjectRoot))
    $properties = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    foreach ($line in [IO.File]::ReadAllLines([IO.Path]::Combine($root, 'gradle.properties'))) {
        if ($line -cmatch '^\s*(mod_id|mod_version|minecraft_version|neo_version|neo_test_versions)(?=[\s=:]|$)') {
            if ($line -cnotmatch '^\s*([a-z_]+)\s*[=:]\s*([a-z0-9_.]+(?:,[a-z0-9_.]+)*)\s*$') {
                throw "Unsupported Gradle property: $line"
            }
            if (!$properties.TryAdd($Matches[1], $Matches[2])) { throw "Duplicate Gradle property: $line" }
        }
    }
    if ($properties.Count -ne 5 -or $properties['mod_id'] -cne 'the_ancient_souls') {
        throw 'Expected the_ancient_souls project with release properties and neo_test_versions.'
    }
    foreach ($key in 'mod_version','minecraft_version','neo_version') {
        if ($properties[$key] -cnotmatch '^[0-9]+\.[0-9]+\.[0-9]+$') { throw "Invalid release property: $key" }
    }
    $baseline = $properties['neo_version']
    $stable = '\A21\.1\.(?:0|[1-9][0-9]{0,5})\z'
    if ($baseline -cnotmatch $stable) { throw "Invalid NeoForge baseline: $baseline" }
    $targets = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($version in $properties['neo_test_versions'].Split(',')) {
        if ($version -cnotmatch $stable -or [version]$version -lt [version]$baseline -or !$targets.Add($version)) {
            throw "Invalid or duplicate NeoForge test version: $version"
        }
    }
    if (!$targets.Contains($baseline)) { throw 'neo_test_versions must include the release baseline.' }
    if (!$PSBoundParameters.ContainsKey('TargetNeoForgeVersion')) { $TargetNeoForgeVersion = $baseline }
    if ($properties['minecraft_version'] -cne '1.21.1' -or !$targets.Contains($TargetNeoForgeVersion)) {
        throw "Unsupported Minecraft or NeoForge deployment target: $TargetNeoForgeVersion"
    }
    $jarName = "the_ancient_souls-$($properties['mod_version']).jar"
    [pscustomobject]@{
        ModId = $properties['mod_id']
        Version = $properties['mod_version']
        MinecraftVersion = $properties['minecraft_version']
        NeoForgeVersion = $TargetNeoForgeVersion
        DefaultNeoForgeVersion = $baseline
        JarName = $jarName
        ArtifactPath = [IO.Path]::Combine($root,'build','libs',$jarName)
        ProjectRoot = $root
    }
}

function Read-TasJarEntry {
    param([IO.Compression.ZipArchive]$Archive, [string]$Name, [int]$Limit)
    $entry = $Archive.GetEntry($Name)
    if (!$entry -or $entry.Length -lt 1 -or $entry.Length -gt $Limit) { throw "Missing or invalid JAR entry: $Name" }
    $stream = $entry.Open()
    try {
        $bytes = [byte[]]::new($entry.Length)
        for ($offset = 0; $offset -lt $bytes.Length; $offset += $count) {
            $count = $stream.Read($bytes, $offset, $bytes.Length - $offset)
            if (!$count) { throw "Truncated entry: $Name" }
        }
        if ($stream.ReadByte() -ne -1) { throw "Oversized entry: $Name" }
        return ,$bytes
    } finally { $stream.Dispose() }
}

function Assert-TasModClass {
    param([byte[]]$Bytes)
    # Java 21 class file. Distinguish a real @Mod(value=...) from an unrelated class
    # renamed to our entry path or an ID occurring only in a string constant.
    if ([BitConverter]::ToString($Bytes,0,8) -cne 'CA-FE-BA-BE-00-00-00-41') { throw 'Invalid Java 21 mod entry point.' }
    $pool = @{}
    $classes = @{}
    $size = 256 * $Bytes[8] + $Bytes[9]
    $pos = 10
    for ($i=1; $i -lt $size; $i++) {
        $tag = $Bytes[$pos++]
        switch ($tag) {
            1 {
                $length = 256 * $Bytes[$pos] + $Bytes[$pos+1]
                $pos += 2
                # All names we use are ASCII, also in modified UTF-8.
                $pool[$i] = [Text.Encoding]::Latin1.GetString($Bytes,$pos,$length)
                $pos += $length
            }
            7 { $classes[$i] = 256 * $Bytes[$pos] + $Bytes[$pos+1]; $pos += 2 }
            { $_ -in 8,16,19,20 } { $pos += 2 }
            { $_ -in 3,4,9,10,11,12,17,18 } { $pos += 4 }
            { $_ -in 5,6 } { $pos += 8; $i++ }
            15 { $pos += 3 }
            default { throw 'Invalid entry point constant pool.' }
        }
    }
    $thisClass = 256 * $Bytes[$pos+2] + $Bytes[$pos+3]
    if ($pool[$classes[$thisClass]] -cne 'dev/theancientsouls/TheAncientSouls') { throw 'Wrong entry point class.' }
    # Skip the interface list and the fields/methods with their length-prefixed attributes.
    $pos += 8 + 2 * (256 * $Bytes[$pos+6] + $Bytes[$pos+7])
    $found = $false
    foreach ($section in 'fields','methods','class') {
        $members = 1
        if ($section -ne 'class') {
            $members = 256 * $Bytes[$pos] + $Bytes[$pos+1]
            $pos += 2
        }
        for ($member=0; $member -lt $members; $member++) {
            if ($section -ne 'class') { $pos += 6 }
            $attributes = 256 * $Bytes[$pos] + $Bytes[$pos+1]
            $pos += 2
            for ($a=0; $a -lt $attributes; $a++) {
                $name = $pool[(256 * $Bytes[$pos] + $Bytes[$pos+1])]
                $length = [Net.IPAddress]::NetworkToHostOrder([BitConverter]::ToInt32($Bytes,$pos+2))
                $pos += 6
                if ($length -lt 0 -or $pos+$length -gt $Bytes.Length) { throw 'Invalid entry point attribute.' }
                if ($section -eq 'class' -and $name -ceq 'RuntimeVisibleAnnotations') {
                    if ($found -or $length -ne 11 -or
                        [BitConverter]::ToString($Bytes,$pos,2) -ne '00-01' -or
                        $pool[(256 * $Bytes[$pos+2] + $Bytes[$pos+3])] -cne 'Lnet/neoforged/fml/common/Mod;' -or
                        [BitConverter]::ToString($Bytes,$pos+4,2) -ne '00-01' -or
                        $pool[(256 * $Bytes[$pos+6] + $Bytes[$pos+7])] -cne 'value' -or
                        $Bytes[$pos+8] -ne 115 -or
                        $pool[(256 * $Bytes[$pos+9] + $Bytes[$pos+10])] -cne 'the_ancient_souls') {
                        throw 'Unexpected mod entry point annotation.'
                    }
                    $found = $true
                }
                $pos += $length
            }
        }
    }
    if (!$found -or $pos -ne $Bytes.Length) { throw 'Missing @Mod or malformed entry point.' }
}

function Get-ModJarIdentity {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$Path)
    $ErrorActionPreference = 'Stop'
    if (![IO.Path]::IsPathFullyQualified($Path)) { throw 'JAR path must be absolute.' }
    $archive = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $names = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
        $testClass = '^dev/theancientsouls/(check|background|gametest)/|' +
            '/(ClientSmoke|[^/]*Tests|CityFixture|WorkshopFixture|Visitor|Survivor|AssemblyInputs|CareSession|DelveBattlePressure|RealmBattleStore)[^/]*\.class$'
        $foreignContent = '^(META-INF/(mods\.toml|jarjar/)|fabric\.mod\.json|quilt\.mod\.json|tas_background\.mixins\.json|' +
            'data/compat_test/|data/minecraft/worldgen/world_preset/flat\.json|data/the_ancient_souls/structure/(empty|site|den_site)\.nbt)|\.(jar|java)$'
        foreach ($entry in $archive.Entries) {
            $name = $entry.FullName
            if (!$names.Add($name) -or $name -match '\\|:|^/|//|(?:^|/)\.{1,2}(?:/|$)|[\x00-\x1f]') {
                throw "Ambiguous JAR entry: $name"
            }
            if ($name -match $foreignContent -or
                ($name -match '\.class$' -and ($name -cnotmatch '^dev/theancientsouls/' -or $name -match $testClass))) {
                throw "Unexpected mod or test content: $name"
            }
        }
        foreach ($required in 'META-INF/MANIFEST.MF','dev/theancientsouls/core/PlayerState.class',
            'dev/theancientsouls/materials/Materials.class','dev/theancientsouls/equipment/Equipment.class',
            'assets/the_ancient_souls/lang/en_us.json','assets/the_ancient_souls/lang/zh_cn.json') {
            $item = $archive.GetEntry($required)
            if (!$item -or !$item.Length) { throw "Missing release content: $required" }
        }
        $metadata = Read-TasJarEntry $archive 'META-INF/neoforge.mods.toml' 65536
        $toml = [Text.UTF8Encoding]::new($false,$true).GetString($metadata).Replace("`r`n","`n")
        # Deliberately accept only the layout emitted by our release template, not general TOML.
        # In particular, do not confuse dependency modId fields or multiline prose with [[mods]].
        $schema = @'
\AmodLoader="javafml"
loaderVersion="\[1,\)"
license="All Rights Reserved"
\n*\[\[mods\]\]
modId="the_ancient_souls"
version="(?<version>[0-9]+\.[0-9]+\.[0-9]+)"
displayName="The Ancient Souls"
description='''\n[^'\x00]*\n'''
\n*\[\[dependencies\.the_ancient_souls\]\]
    modId="neoforge"
    type="required"
    versionRange="\[(?<neo>[0-9]+\.[0-9]+\.[0-9]+),\)"
    ordering="NONE"
    side="BOTH"
\n*\[\[dependencies\.the_ancient_souls\]\]
    modId="minecraft"
    type="required"
    versionRange="\[(?<mc>[0-9]+\.[0-9]+\.[0-9]+)\]"
    ordering="NONE"
    side="BOTH"
(?:\n*\[\[mixins\]\]\nconfig="(?<config>the_ancient_souls\.[a-z_]+\.mixins\.json)"\n)+\n*\z
'@
        $match = [regex]::Match($toml, $schema.Replace("`r`n","`n"))
        if (!$match.Success) { throw 'Invalid, multi-mod or unrecognized NeoForge metadata.' }
        $configs = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($config in $match.Groups['config'].Captures) {
            if (!$configs.Add($config.Value) -or !$archive.GetEntry($config.Value)) { throw 'Invalid mixin configuration.' }
        }
        Assert-TasModClass (Read-TasJarEntry $archive 'dev/theancientsouls/TheAncientSouls.class' 1048576)
        [pscustomobject]@{
            ModId = 'the_ancient_souls'
            Version = $match.Groups['version'].Value
            NeoForgeVersion = $match.Groups['neo'].Value
            MinecraftVersion = $match.Groups['mc'].Value
        }
    } finally { $archive.Dispose() }
}

# Apply the release baseline only to new builds. Backups can legitimately contain
# older target-specific jars whose bytes must survive a same-target rollback.
function Assert-ModReleaseIdentity($Project, [string]$Path) {
    $jar = Get-ModJarIdentity -Path $Path
    foreach ($property in 'ModId','Version','MinecraftVersion') {
        if ($jar.$property -cne $Project.$property) { throw "Release metadata mismatch: $property" }
    }
    if ($jar.NeoForgeVersion -cne $Project.DefaultNeoForgeVersion -or
        [version]$jar.NeoForgeVersion -gt [version]$Project.NeoForgeVersion) {
        throw "Release NeoForge minimum $($jar.NeoForgeVersion) does not match baseline $($Project.DefaultNeoForgeVersion) and target $($Project.NeoForgeVersion)."
    }
}

function Build-ModArtifact {
    [CmdletBinding()]
    [OutputType([string])]
    param([Parameter(Mandatory)]$Project, [switch]$Offline)
    $ErrorActionPreference = 'Stop'
    $current = Get-ModProject -ProjectRoot $Project.ProjectRoot -TargetNeoForgeVersion $Project.NeoForgeVersion
    foreach ($property in $current.PSObject.Properties.Name) {
        if ($Project.$property -cne $current.$property) { throw "Project settings changed: $property" }
    }
    $root = $current.ProjectRoot
    $wrapper = [IO.Path]::Combine($root, $(if ($IsWindows) { 'gradlew.bat' } else { 'gradlew' }))
    if (![IO.File]::Exists($wrapper)) { throw "Missing Gradle wrapper: $wrapper" }
    $nonce = [guid]::NewGuid().ToString('N')
    $initFile = [IO.Path]::Combine([IO.Path]::GetTempPath(),"tas-release-$nonce.gradle")
    $flags = @('--console=plain','--no-configuration-cache','--no-build-cache','--init-script',$initFile)
    if ($Offline) { $flags += '--offline' }
    $expected = $current.ArtifactPath

    # A user-level gradle.properties or ORG_GRADLE_PROJECT_* may silently select a test
    # source set. Require a fresh :jar execution without cleaning saves or other builds.
    $init = @'
gradle.beforeProject { p ->
    if (p.path != ':') return
    if (p.providers.gradleProperty('neo_version').orNull != '@BASELINE@') {
        throw new GradleException('Refusing a NeoForge override on the release build')
    }
    ['verifySave','gameTests','smokeClient','probe_neo_version'].each { key ->
        if (p.providers.gradleProperty(key).isPresent()) {
            throw new GradleException("Refusing test profile on release build: " + key)
        }
    }
    p.tasks.withType(org.gradle.api.tasks.bundling.Jar).configureEach { task ->
        if (task.name == 'jar') {
            task.outputs.upToDateWhen { false }
            task.doLast {
                println 'TAS_RELEASE_@NONCE@=' + task.archiveFile.get().asFile.absolutePath
            }
        }
    }
}
'@
    $receipt = "TAS_RELEASE_$nonce="
    $produced = [Collections.Generic.List[string]]::new()
    $file = [IO.File]::Open($initFile,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    try {
        try {
            $bytes = [Text.Encoding]::UTF8.GetBytes($init.Replace('@NONCE@',$nonce).Replace('@BASELINE@',$current.DefaultNeoForgeVersion))
            $file.Write($bytes,0,$bytes.Length)
        } finally { $file.Dispose() }
        Push-Location -LiteralPath $root
        try {
            & $wrapper @flags build 2>&1 | ForEach-Object {
                $line = [string]$_
                if ($line.StartsWith($receipt,[StringComparison]::Ordinal)) {
                    $produced.Add($line.Substring($receipt.Length))
                } else { Write-Host $line }
            }
            if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE." }
        } finally { Pop-Location }
    } finally { [IO.File]::Delete($initFile) }

    if ($produced.Count -ne 1 -or $produced[0] -cne $expected -or ![IO.File]::Exists($expected)) {
        throw "Gradle did not produce exactly one fresh release at $expected"
    }
    Assert-ModReleaseIdentity $current $expected
    return $expected
}

function Test-DeploymentLoad($Project, [string]$Artifact, [string]$Digest, [switch]$Offline) {
    $init = Join-Path $PSScriptRoot 'deployment_probe/verify_load.gradle'
    if (!(Test-Path -LiteralPath $init -PathType Leaf)) { throw '缺少部署加载测试。' }
    if ($Artifact -cne $Project.ArtifactPath -or (Get-FileHash -LiteralPath $Artifact -Algorithm SHA256).Hash -ne $Digest) {
        throw '待验证的正式包路径或 SHA-256 不符。'
    }
    $flags = @('--console=plain','--no-configuration-cache','-I',$init,"-Pprobe_neo_version=$($Project.NeoForgeVersion)")
    if ($Offline) { $flags += '--offline' }
    $marker = "TAS_DEPLOY_PROBE_OK neo=$($Project.NeoForgeVersion) mod=$($Project.Version) jar="
    $logDir = [IO.Directory]::CreateDirectory((Join-Path $Project.ProjectRoot 'build/deployment/probes'))
    $log = Join-Path $logDir.FullName ('load_' + [guid]::NewGuid().ToString('N') + '.log')
    Push-Location -LiteralPath $Project.ProjectRoot
    try {
        $wrapper = if ($IsWindows) { '.\gradlew.bat' } else { './gradlew' }
        & $wrapper @flags runGameTestServer *> $log
        if ($LASTEXITCODE -ne 0 -or
            !(Select-String -LiteralPath $log -SimpleMatch -CaseSensitive -Quiet -Pattern $marker) -or
            !(Select-String -LiteralPath $log -SimpleMatch -Quiet -Pattern 'All 1 required tests passed') -or
            (Get-FileHash -LiteralPath $Artifact -Algorithm SHA256).Hash -ne $Digest) {
            throw "正式包单项加载验证失败或产物发生变化。请检查 $log"
        }
    } finally { Pop-Location }
    return $log
}
