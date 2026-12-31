#requires -Version 7.2
# Offline regression test. No transport implementation or deployment entry point is loaded.
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'mod_artifact.ps1')
. (Join-Path $PSScriptRoot 'mod_transaction.ps1')

function Assert-TestCondition([bool]$Ok, [string]$Message) {
    if (-not $Ok) { throw "[$script:caseName] $Message" }
}

function Assert-TestFailure([scriptblock]$Action) {
    $failed = $false
    try { $null = & $Action }
    catch { $failed = $true }
    Assert-TestCondition $failed 'An unsafe operation succeeded'
}

# Enforce the production transport's naming restrictions even when a test expects an error.
# A mock contract violation remains fatal after the transaction catches and rethrows it.
function Assert-Transport([bool]$Ok, [string]$Message) {
    if (-not $Ok) { $script:transportError = $Message; throw $Message }
}

function Get-TestRemote([string]$AliasName, [string]$Name) {
    Assert-Transport ($AliasName -ceq $script:session.AliasName) 'Unexpected target alias'
    Assert-Transport ($Name -cmatch '^the_ancient_souls-[0-9A-Za-z][0-9A-Za-z._+-]*\.jar(?:\.[0-9a-fA-F]{32}\.(?:part|old))?$' -and
        -not $Name.Contains('..')) "Unexpected remote name: $Name"
    return [IO.Path]::Combine($script:mods, $Name)
}

function Get-TestFile([string]$LocalPath) {
    $absolute = [IO.Path]::GetFullPath($LocalPath)
    Assert-Transport ($absolute.StartsWith($script:caseRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::Ordinal)) "Outside test directory: $absolute"
    return $absolute
}

function Get-RemoteModNames([string]$AliasName) {
    Assert-Transport ($AliasName -ceq $script:session.AliasName) 'Unexpected list target'
    foreach ($file in [IO.Directory]::EnumerateFiles($script:mods)) {
        [IO.Path]::GetFileName($file)
    }
}

function Send-SftpFile([string]$AliasName, [string]$RemotePath, [string]$LocalPath) {
    Assert-Transport ($RemotePath.StartsWith('/mods/') -and $RemotePath.EndsWith('.part')) 'Upload must target a stage'
    $to = Get-TestRemote $AliasName $RemotePath.Substring(6)
    $script:writes++
    [IO.File]::Copy((Get-TestFile $LocalPath), $to, $false)
}

function Receive-SftpFile([string]$AliasName, [string]$RemotePath, [string]$LocalPath) {
    Assert-Transport ($RemotePath.StartsWith('/mods/')) 'Download outside mods'
    $from = Get-TestRemote $AliasName $RemotePath.Substring(6)
    $to = Get-TestFile $LocalPath
    [IO.File]::Copy($from, $to, $true)
    if (($script:fault -eq 'stage-read' -and $from.EndsWith('.part')) -or
        ($script:fault -eq 'retired-read' -and $from.EndsWith('.old')) -or
        ($script:fault -eq 'final-read' -and $script:promoted -and $from.EndsWith('.jar'))) {
        [IO.File]::AppendAllText($to, 'damaged in transit')
        $script:fault = ''
    }
}

function Rename-SftpMod([string]$AliasName, [string]$FromName, [string]$ToName) {
    $from = Get-TestRemote $AliasName $FromName
    $to = Get-TestRemote $AliasName $ToName
    $up = $ToName.EndsWith('.jar')
    $plain, $stage = if ($up) { $ToName, $FromName } else { $FromName, $ToName }
    Assert-Transport ($plain.EndsWith('.jar') -and $stage.StartsWith($plain + '.')) 'Cross-name rename'
    $script:writes++
    if ($script:fault -eq 'blocked-undo' -and $FromName.EndsWith('.old')) {
        $script:fault = ''
        throw 'Simulated interruption before rollback could restore the retired file'
    }
    [IO.File]::Move($from, $to)
    if ($FromName.EndsWith('.part')) { $script:promoted = $true }
    if ($ToName.EndsWith('.old')) { $script:retired++ }
    if ($script:fault -eq 'interrupt' -and $ToName.EndsWith('.old')) {
        $script:fault = 'blocked-undo'
        throw 'Simulated connection loss during retirement'
    }
    if (($script:fault -eq 'promote-ack' -and $FromName.EndsWith('.part')) -or
        ($script:fault -eq 'retire-ack' -and $script:retired -eq 2)) {
        $script:fault = ''
        throw 'Simulated lost ACK after a successful rename'
    }
}

function Remove-SftpStage([string]$AliasName, [string]$Name) {
    $target = Get-TestRemote $AliasName $Name
    Assert-Transport ($Name.EndsWith('.part') -or $Name.EndsWith('.old')) 'Attempt to delete an installed jar'
    $script:writes++
    [IO.File]::Delete($target)
}

# Generate tiny Java 21 class files with a normal public Object constructor. The entry
# point has a RuntimeVisibleAnnotations attribute, so the real @Mod check runs too.
function New-TestClass([string]$ClassName, [string]$ModId) {
    $buffer = [IO.MemoryStream]::new()
    try {
        $buffer.Write([byte[]]@(202,254,186,190,0,0,0,65,0,14))
        foreach ($name in $ClassName,'java/lang/Object','<init>','()V','Code',
            'RuntimeVisibleAnnotations','Lnet/neoforged/fml/common/Mod;','value',$ModId) {
            $encoded = [Text.Encoding]::ASCII.GetBytes($name)
            $buffer.Write([byte[]]@(1,0,$encoded.Length))
            $buffer.Write($encoded)
        }
        # Class #10, Object #11, constructor name/type #12, Object.<init> #13.
        $buffer.Write([byte[]]@(7,0,1, 7,0,2, 12,0,3,0,4, 10,0,11,0,12,
            0,33,0,10,0,11, 0,0,0,0, 0,1, 0,1,0,3,0,4, 0,1,
            0,5,0,0,0,17, 0,1,0,1, 0,0,0,5, 42,183,0,13,177, 0,0,0,0))
        if ($ClassName -ceq 'dev/theancientsouls/TheAncientSouls') {
            $buffer.Write([byte[]]@(0,1, 0,6,0,0,0,11, 0,1,0,7,0,1,0,8,115,0,9))
        } else { $buffer.Write([byte[]]@(0,0)) }
        return ,$buffer.ToArray()
    } finally { $buffer.Dispose() }
}

function New-TestJar([string]$Path, [string]$Version, [string]$Payload,
                     [string]$ModId='the_ancient_souls', [string]$Annotation=$ModId,
                     [string]$NeoForgeVersion='21.1.268') {
    $metadata = @"
modLoader="javafml"
loaderVersion="[1,)"
license="All Rights Reserved"

[[mods]]
modId="$ModId"
version="$Version"
displayName="The Ancient Souls"
description='''
Offline transaction test
'''

[[dependencies.$ModId]]
    modId="neoforge"
    type="required"
    versionRange="[$NeoForgeVersion,)"
    ordering="NONE"
    side="BOTH"

[[dependencies.$ModId]]
    modId="minecraft"
    type="required"
    versionRange="[1.21.1]"
    ordering="NONE"
    side="BOTH"

[[mixins]]
config="the_ancient_souls.souls.mixins.json"

"@
    $entries = @{
        'META-INF/MANIFEST.MF' = "Manifest-Version: 1.0`r`n`r`n"
        'META-INF/neoforge.mods.toml' = $metadata
        'the_ancient_souls.souls.mixins.json' = '{"package":"dev.theancientsouls.mixin","mixins":[]}'
        'assets/the_ancient_souls/lang/en_us.json' = '{}'
        'assets/the_ancient_souls/lang/zh_cn.json' = '{}'
        'fixture.txt' = $Payload
    }
    foreach ($name in 'TheAncientSouls','materials/Materials','equipment/Equipment','core/PlayerState') {
        $entries["dev/theancientsouls/$name.class"] = New-TestClass "dev/theancientsouls/$name" $Annotation
    }
    $archive = [IO.Compression.ZipFile]::Open($Path, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($entry in $entries.GetEnumerator()) {
            $stream = $archive.CreateEntry($entry.Key).Open()
            try {
                if ($entry.Value -is [byte[]]) { $stream.Write($entry.Value) }
                else { $stream.Write([Text.Encoding]::UTF8.GetBytes($entry.Value)) }
            } finally { $stream.Dispose() }
        }
    } finally { $archive.Dispose() }
}

function Test-SftpModDirectory([string]$AliasName) {
    Assert-Transport ($AliasName -ceq $script:session.AliasName) 'Unexpected directory check'
    return [IO.Directory]::Exists($script:mods)
}

function New-SftpModDirectory([string]$AliasName) {
    Assert-Transport ($AliasName -ceq $script:session.AliasName) 'Unexpected directory creation'
    $null = [IO.Directory]::CreateDirectory($script:mods)
}

function Get-TestHash([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash
}

function Get-TestSnapshot {
    $rows = foreach ($path in [IO.Directory]::GetFiles($script:mods)) {
        if ($path -match '\.jar$') { [IO.Path]::GetFileName($path) + '=' + (Get-TestHash $path) }
    }
    return (@($rows | Sort-Object) -join ',')
}

function Deploy-TestBuild {
    $script:backups = Join-Path $script:caseRoot ([guid]::NewGuid().ToString('N'))
    $null = [IO.Directory]::CreateDirectory($script:backups)
    Invoke-ModTransaction @session -ArtifactPath $script:artifact -Directory $script:backups
}

function Restore-TestBuild {
    $temp = Join-Path $script:caseRoot ([guid]::NewGuid().ToString('N'))
    $null = [IO.Directory]::CreateDirectory($temp)
    Restore-ModTransaction @session -Directory $script:backups -RecoveryDirectory $temp
}

function Assert-TestRelease {
    $jars = @([IO.Directory]::GetFiles($script:mods, 'the_ancient_souls-*.jar'))
    Assert-TestCondition ($jars.Count -eq 1 -and $jars[0] -ceq $script:installed) 'Unexpected release set'
    Assert-TestCondition ((Get-TestHash $script:installed) -eq (Get-TestHash $script:artifact)) 'Published bytes differ'
    Assert-TestCondition (@([IO.Directory]::GetFiles($script:mods) | Where-Object { $_ -match '\.(part|old)$' }).Count -eq 0) 'Stage left after successful install'
}

function Assert-TestRefusal([scriptblock]$Action) {
    $expected = Get-TestSnapshot
    $ops = $script:writes
    Assert-TestFailure $Action
    Assert-TestCondition ((Get-TestSnapshot) -ceq $expected -and $ops -eq $script:writes) 'Refusal must occur before modifying remote files'
}

function Invoke-TestCase([string]$Name, [scriptblock]$Action) {
    $script:caseName = $Name
    $script:caseRoot = Join-Path $script:testRoot $Name
    $script:mods = Join-Path $script:caseRoot 'server/mods'
    $projectRoot = Join-Path $script:caseRoot 'project'
    $null = [IO.Directory]::CreateDirectory($script:mods)
    $null = [IO.Directory]::CreateDirectory([IO.Path]::Combine($projectRoot,'build','libs'))
    [IO.File]::WriteAllText((Join-Path $projectRoot 'gradle.properties'), @'
mod_id=the_ancient_souls
mod_version=0.54.2
minecraft_version=1.21.1
neo_version=21.1.264
neo_test_versions=21.1.264,21.1.268,21.1.269
'@)
    $script:session = @{
        AliasName = 'offline_fixture'
        Project = Get-ModProject -ProjectRoot $projectRoot -TargetNeoForgeVersion '21.1.268'
    }
    $script:artifact = [IO.Path]::Combine($projectRoot,'build','libs','the_ancient_souls-0.54.2.jar')
    $script:installed = Join-Path $script:mods $script:session.Project.JarName
    $script:oldA = Join-Path $script:mods 'the_ancient_souls-0.54.0.jar'
    $script:oldB = Join-Path $script:mods 'the_ancient_souls-0.54.1.jar'
    $script:fault = ''
    $script:transportError = ''
    $script:promoted = $false
    $script:retired = 0
    $script:writes = 0
    New-TestJar $script:artifact '0.54.2' 'release' -NeoForgeVersion '21.1.264'
    $world = Join-Path $script:caseRoot 'server/world/level.dat'
    $null = [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($world))
    [IO.File]::WriteAllText($world, 'preserve save bytes')
    $other = Join-Path $script:mods 'other_mod-9.9.jar'
    if ($Name -ne 'empty') {
        New-TestJar $other '9.9' 'foreign' 'other_mod'
        $foreignHash = Get-TestHash $other
    }
    & $Action
    Assert-TestCondition ($script:transportError -eq '') $script:transportError
    Assert-TestCondition ([IO.File]::ReadAllText($world) -ceq 'preserve save bytes') 'Save changed'
    if ($Name -ne 'empty') { Assert-TestCondition ((Get-TestHash $other) -eq $foreignHash) 'Other mod changed' }
    $script:passed++
    Write-Host "PASS $Name"
}

$script:passed = 0
$base = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$testName = 'tas-offline-' + [Guid]::NewGuid().ToString('N')
$script:testRoot = [IO.Path]::Combine($base,$testName)
$null = New-Item -ItemType Directory -Path $script:testRoot -ErrorAction Stop
try {
    Invoke-TestCase 'shared-release' {
        $default = Get-ModProject -ProjectRoot $projectRoot
        Assert-TestCondition ($default.NeoForgeVersion -ceq '21.1.264') 'Wrong default deployment target'
        foreach ($target in '21.1.264','21.1.268','21.1.269') {
            $project = Get-ModProject -ProjectRoot $projectRoot -TargetNeoForgeVersion $target
            Assert-TestCondition ($project.ArtifactPath -ceq $script:artifact -and
                $project.DefaultNeoForgeVersion -ceq '21.1.264' -and $project.NeoForgeVersion -ceq $target) 'Wrong shared artifact or transaction target'
            Assert-ModReleaseIdentity $project $script:artifact
        }
        foreach ($target in '21.1.263','21.1.265','21.1.270','21.2.269','21.1.269-beta','21.1.0269','21.1.268,21.1.269') {
            Assert-TestFailure { Get-ModProject -ProjectRoot $projectRoot -TargetNeoForgeVersion $target }
        }
        $highest = Get-ModProject -ProjectRoot $projectRoot -TargetNeoForgeVersion '21.1.269'
        foreach ($minimum in '21.1.263','21.1.268','21.1.269','21.1.270') {
            $otherJar = Join-Path $script:caseRoot "wrong-minimum-$minimum.jar"
            New-TestJar $otherJar '0.54.2' 'wrong minimum' -NeoForgeVersion $minimum
            Assert-TestFailure { Assert-ModReleaseIdentity $default $otherJar }
            Assert-TestFailure { Assert-ModReleaseIdentity $highest $otherJar }
        }
        $file = Join-Path $projectRoot 'gradle.properties'
        $valid = [IO.File]::ReadAllText($file)
        foreach ($invalid in '21.1.268','21.1.264,21.1.263','21.1.264,21.1.264','21.1.264,','21.1.264,21.2.269') {
            [IO.File]::WriteAllText($file,$valid.Replace('21.1.264,21.1.268,21.1.269',$invalid))
            Assert-TestFailure { Get-ModProject -ProjectRoot $projectRoot }
        }
    }
    Invoke-TestCase 'legacy-target-rollback' {
        New-TestJar $script:oldA '0.54.0' 'old 268 build' -NeoForgeVersion '21.1.268'
        $before = Get-TestSnapshot
        $null = Deploy-TestBuild
        $manifest = Get-Content -Raw -LiteralPath (Join-Path $script:backups 'manifest.json') | ConvertFrom-Json
        Assert-TestCondition ($manifest.Schema -eq 1 -and $manifest.NeoForgeVersion -ceq '21.1.268') 'Lost original transaction target'
        foreach ($target in '21.1.264','21.1.269') {
            $script:session.Project = Get-ModProject -ProjectRoot $projectRoot -TargetNeoForgeVersion $target
            Assert-TestRefusal { Restore-TestBuild }
        }
        $script:session.Project = Get-ModProject -ProjectRoot $projectRoot -TargetNeoForgeVersion '21.1.268'
        $null = Restore-TestBuild
        Assert-TestCondition ((Get-TestSnapshot) -ceq $before) 'Original target-specific JAR was not restored'
    }
    Invoke-TestCase 'empty' {
        $identity = Get-ModJarIdentity -Path $script:artifact
        Assert-TestCondition ($identity.ModId -ceq $script:session.Project.ModId -and $identity.Version -ceq '0.54.2') 'Bad JAR identity'
        $result = Deploy-TestBuild
        Assert-TestCondition ($result.Changed -and $result.Before.Count -eq 0 -and $result.After.Count -eq 1) 'Initial install was not recorded'
        Assert-TestRelease
        $undo = Restore-TestBuild
        Assert-TestCondition ($undo.Changed -and (Get-TestSnapshot) -eq '') 'First install not undone'
    }
    Invoke-TestCase 'unchanged' {
        [IO.File]::Copy($script:artifact,$script:installed)
        $result = Deploy-TestBuild
        Assert-TestCondition (-not $result.Changed -and $script:writes -eq 0) 'Repeated deployment wrote remotely'
        Assert-TestRelease
    }
    Invoke-TestCase 'two-old-releases' {
        New-TestJar $script:oldA '0.54.0' 'first'
        New-TestJar $script:oldB '0.54.1' 'second'
        $before = Get-TestSnapshot
        $result = Deploy-TestBuild
        Assert-TestCondition ($result.Changed -and $result.Before.Count -eq 2 -and $result.After.Count -eq 1) 'Bad replacement inventory'
        Assert-TestRelease
        foreach ($backup in $result.Before) {
            $file = Join-Path $result.Directory $backup.Name
            Assert-TestCondition ((Get-TestHash $file) -eq $backup.Sha256) 'Backup hash mismatch'
        }
        $undo = Restore-TestBuild
        Assert-TestCondition ($undo.Changed -and (Get-TestSnapshot) -ceq $before) 'Restore did not recover both originals'
        $again = Restore-TestBuild
        Assert-TestCondition (-not $again.Changed -and (Get-TestSnapshot) -ceq $before) 'Restore not idempotent'
    }
    Invoke-TestCase 'same-filename' {
        New-TestJar $script:installed '0.54.2' 'obsolete build'
        $before = Get-TestSnapshot
        $result = Deploy-TestBuild
        Assert-TestCondition $result.Changed 'Same name hid different content'
        Assert-TestRelease
        $null = Restore-TestBuild
        Assert-TestCondition ((Get-TestSnapshot) -ceq $before) 'Old same-name bytes not recovered'
    }
    foreach ($invalid in 'wrong-id','wrong-annotation','wrong-version','damaged') {
        Invoke-TestCase $invalid {
            switch ($invalid) {
                'wrong-id' { New-TestJar $script:oldA '0.54.0' 'impostor' 'other_mod' }
                'wrong-annotation' { New-TestJar $script:oldA '0.54.0' 'impostor' 'the_ancient_souls' 'other_mod' }
                'wrong-version' { New-TestJar $script:oldA '0.54.1' 'misnamed' }
                'damaged' { [IO.File]::WriteAllText($script:oldA,'not a ZIP') }
            }
            if ($invalid -ne 'wrong-version') { Assert-TestFailure { Get-ModJarIdentity -Path $script:oldA } }
            Assert-TestRefusal { Deploy-TestBuild }
        }
    }
    foreach ($failure in 'stage-read','retired-read','final-read','retire-ack','promote-ack') {
        Invoke-TestCase $failure {
            New-TestJar $script:oldA '0.54.0' 'first'
            New-TestJar $script:oldB '0.54.1' 'second'
            $before = Get-TestSnapshot
            $script:fault = $failure
            Assert-TestFailure { Deploy-TestBuild }
            Assert-TestCondition ($script:fault -ceq '') "Did not reach $failure"
            Assert-TestCondition ((Get-TestSnapshot) -ceq $before) 'Rollback lost or changed installed bytes'
            if ($failure -eq 'stage-read') {
                Assert-TestCondition ($script:retired -eq 0) 'Old release removed before upload verification'
            }
            if ($failure -eq 'retired-read') {
                Assert-TestCondition (-not $script:promoted) 'Promoted without verifying .old'
            }
        }
    }
    foreach ($scenario in 'interrupted','lost-proof','damaged-proof') {
        Invoke-TestCase $scenario {
            New-TestJar $script:oldA '0.54.0' 'first'
            New-TestJar $script:oldB '0.54.1' 'second'
            $before = Get-TestSnapshot
            $script:fault = 'interrupt'
            Assert-TestFailure { Deploy-TestBuild }
            $stages = [IO.Directory]::GetFiles($script:mods,'*.old')
            Assert-TestCondition ($script:fault -eq '' -and $stages.Count -eq 1 -and
                [IO.Directory]::GetFiles($script:mods,'*.part').Count -eq 1) 'Missing recovery evidence'
            switch ($scenario) {
                'interrupted' {
                    $restored = Restore-TestBuild
                    Assert-TestCondition ($restored.Changed -and (Get-TestSnapshot) -ceq $before) 'Recovery lost original files'
                }
                'lost-proof' {
                    [IO.File]::Move($stages[0], (Join-Path $script:caseRoot 'quarantined.old'))
                    Assert-TestRefusal { Restore-TestBuild }
                }
                'damaged-proof' {
                    [IO.File]::AppendAllText($stages[0],' ')
                    Assert-TestRefusal { Restore-TestBuild }
                }
            }
        }
    }
    Invoke-TestCase 'restore-ack' {
        New-TestJar $script:oldA '0.54.0' 'first'
        New-TestJar $script:oldB '0.54.1' 'second'
        $null = Deploy-TestBuild
        $before = Get-TestSnapshot
        $script:fault = 'promote-ack'
        Assert-TestFailure { Restore-TestBuild }
        Assert-TestCondition ($script:fault -eq '' -and (Get-TestSnapshot) -ceq $before) 'Rollback of restore failed'
        Assert-TestRelease
    }
    foreach ($scenario in 'empty-origin','bad-empty-origin-proof') {
        Invoke-TestCase $scenario {
            # Simulate loss of power while restoring two releases into an empty target.
            # The first promotion finished, so only the second .part can prove the interruption.
            $script:backups = Join-Path $script:caseRoot 'reverse-journal'
            $null = [IO.Directory]::CreateDirectory($script:backups)
            $id = [guid]::NewGuid().ToString('N')
            $stage = "$script:oldB.$id.part"
            $empty = Get-TestSnapshot
            New-TestJar $script:oldA '0.54.0' 'first'
            New-TestJar $stage '0.54.1' 'second'
            $manifest = @{
                Schema=1; AliasName=$script:session.AliasName; ModId=$script:session.Project.ModId
                TransactionId=$id; MinecraftVersion='1.21.1'; NeoForgeVersion='21.1.268'
                Before=@(); After=@(
                    @{Name=[IO.Path]::GetFileName($script:oldA); Version='0.54.0'; Sha256=Get-TestHash $script:oldA}
                    @{Name=[IO.Path]::GetFileName($script:oldB); Version='0.54.1'; Sha256=Get-TestHash $stage}
                )
            }
            $json = Join-Path $script:backups 'manifest.json'
            [IO.File]::WriteAllText($json, (ConvertTo-Json -InputObject $manifest -Depth 6))
            [IO.File]::WriteAllText((Join-Path $script:backups 'manifest.sha256'), (Get-TestHash $json))
            if ($scenario -eq 'empty-origin') {
                $restored = Restore-TestBuild
                Assert-TestCondition ($restored.Changed -and (Get-TestSnapshot) -ceq $empty) 'Incomplete reverse deployment was not undone'
            } else {
                [IO.File]::AppendAllText($stage,' ')
                Assert-TestRefusal { Restore-TestBuild }
            }
        }
    }
    foreach ($corruption in 'backup','manifest','remote-drift') {
        Invoke-TestCase $corruption {
            New-TestJar $script:oldA '0.54.0' 'first'
            $null = Deploy-TestBuild
            Assert-TestRelease
            $file = switch ($corruption) {
                'backup' { Join-Path $script:backups ([IO.Path]::GetFileName($script:oldA)) }
                'manifest' { Join-Path $script:backups 'manifest.json' }
                'remote-drift' { $script:installed }
            }
            # Trailing whitespace still permits JSON/ZIP parsing; the digest must change.
            [IO.File]::AppendAllText($file,' ')
            Assert-TestRefusal { Restore-TestBuild }
        }
    }
    Write-Host "PASS offline deployment scenarios: $script:passed"
} finally {
    $item = Get-Item -LiteralPath $script:testRoot -Force
    if ($item.Name -cne $testName -or $item.Parent.FullName -ne [IO.DirectoryInfo]::new($base).FullName.TrimEnd([IO.Path]::DirectorySeparatorChar) -or
        ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Unexpected test cleanup path' }
    Remove-Item -LiteralPath $item.FullName -Recurse -Force
}
