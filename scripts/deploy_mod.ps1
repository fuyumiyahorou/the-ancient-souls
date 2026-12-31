#requires -Version 7.2
<#
.SYNOPSIS
Inspect, build, plan, deploy, restore or read logs on the configured SFTP server.
.DESCRIPTION
Defaults to a read-only inspection. -ServerStopped acknowledges a fresh panel check.
See docs/remote_deployment.md. No operation invokes a shell on the server.
#>
[CmdletBinding()]
param(
    [ValidateSet('Inspect','Build','Plan','Deploy','Rollback','Logs')]
    [string]$Action = 'Inspect',
    [ValidatePattern('\A[A-Za-z][A-Za-z0-9_-]{0,63}\z')]
    [string]$AliasName = 'mc_fuyumiya',
    [string]$TargetNeoForgeVersion = '21.1.264',
    [switch]$ServerStopped,
    [switch]$Offline,
    [switch]$VerifyLoad,
    [ValidatePattern('\A[0-9a-fA-F]{64}\z')]
    [string]$ExpectedSha256,
    [string]$BackupDirectory,
    [ValidateSet('latest.log','debug.log')]
    [string]$LogName = 'latest.log'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$writeRemote = $Action -in 'Deploy','Rollback'
$buildLocal = $Action -in 'Build','Plan','Deploy'
if ($writeRemote -and !$ServerStopped) {
    throw '请先确认 Pterodactyl 面板显示已停止，再显式添加 -ServerStopped。'
}
if (($Action -eq 'Rollback') -ne (![string]::IsNullOrWhiteSpace($BackupDirectory))) {
    throw '仅 Rollback 需要提供 -BackupDirectory 备份目录绝对路径。'
}
if (!$buildLocal -and ($VerifyLoad -or $ExpectedSha256)) { throw '仅构建、预演或发布时可指定 -ExpectedSha256 或 -VerifyLoad。' }
if ($AliasName -match '^(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])$') { throw 'Invalid alias.' }

. (Join-Path $PSScriptRoot 'mod_artifact.ps1')
. (Join-Path $PSScriptRoot 'sftp_client.ps1')
. (Join-Path $PSScriptRoot 'server_inspection.ps1')
. (Join-Path $PSScriptRoot 'mod_transaction.ps1')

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
        & .\gradlew.bat @flags runGameTestServer *> $log
        if ($LASTEXITCODE -ne 0 -or
            !(Select-String -LiteralPath $log -SimpleMatch -CaseSensitive -Quiet -Pattern $marker) -or
            !(Select-String -LiteralPath $log -SimpleMatch -Quiet -Pattern 'All 1 required tests passed') -or
            (Get-FileHash -LiteralPath $Artifact -Algorithm SHA256).Hash -ne $Digest) {
            throw "正式包单项加载验证失败或产物发生变化。请检查 $log"
        }
    } finally { Pop-Location }
    return $log
}

# A renamed copy still registers the same mod ID. Read other jars into private scratch
# files, never load classes or issue any remote write for a noncanonical name.
function Assert-NoRenamedMod([string[]]$Names, [string]$Directory, [string]$AliasName) {
    foreach ($name in $Names) {
        if ($name -notmatch '\.jar\s*$' -or $name -cmatch '^the_ancient_souls-') { continue }
        $temp = Join-Path $Directory ('check_' + [guid]::NewGuid().ToString('N') + '.tmp')
        try {
            Receive-SftpFile -AliasName $AliasName -RemotePath "/mods/$name" -LocalPath $temp
            $zip = [IO.Compression.ZipFile]::OpenRead($temp)
            try {
                if ($zip.GetEntry('dev/theancientsouls/TheAncientSouls.class')) {
                    throw "疑似改名的本项目 JAR，保留原文件并停止操作。请核查 $name"
                }
                foreach ($entry in $zip.Entries) {
                    if ($entry.FullName -cnotin 'META-INF/neoforge.mods.toml','META-INF/mods.toml') { continue }
                    if ($entry.Length -gt 1048576) { throw "Mod 元数据异常，请核查 $name" }
                    $reader = [IO.StreamReader]::new($entry.Open())
                    try { $meta = $reader.ReadToEnd() } finally { $reader.Dispose() }
                    # A dependency on this project does not make the other jar ours.
                    if ($meta -match '(?ms)^\s*\[\[\s*mods\s*\]\](?:(?!^\s*\[).)*?^\s*modId\s*=\s*["'']the_ancient_souls["'']') {
                        throw "发现同 ID 的非标准文件，请核查 $name"
                    }
                }
            } finally { $zip.Dispose() }
        } finally {
            if ([IO.File]::Exists($temp)) { [IO.File]::Delete($temp) }
        }
    }
}

$root = Split-Path -Parent $PSScriptRoot
$project = Get-ModProject -ProjectRoot $root -TargetNeoForgeVersion $TargetNeoForgeVersion
$homeDir = [IO.Path]::Combine((Split-Path -Parent $root), 'server_artifacts')
$lock = $null
try {
    if ($writeRemote -or $buildLocal) {
        $null = [IO.Directory]::CreateDirectory($homeDir)
        $lock = [IO.File]::Open((Join-Path $homeDir 'deploy_mod.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
    }
    $result = [ordered]@{Action=$Action; ModVersion=$project.Version; TargetNeoForgeVersion=$project.NeoForgeVersion}
    if ($buildLocal) {
        $jar = Build-ModArtifact -Project $project -Offline:$Offline
        $sha = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
        if ($ExpectedSha256 -and $ExpectedSha256 -ne $sha) { throw "构建产物与预期 SHA-256 不符，已中止。实际值 $sha" }
        $result.Artifact = $jar
        $result.Sha256 = $sha
        if ($VerifyLoad) { $result.ProbeLog = Test-DeploymentLoad $project $jar $sha -Offline:$Offline }
        if ($Action -eq 'Build') { return [pscustomobject]$result }
    }

    $stamp = (Get-Date -Format 'yyyyMMdd_HHmmss_fff') + '_' + $Action.ToLowerInvariant() + '_' + [guid]::NewGuid().ToString('N').Substring(0,8)
    $runDir = [IO.Directory]::CreateDirectory([IO.Path]::Combine($homeDir,$AliasName,$stamp)).FullName
    $null = Get-TransactionPath $runDir $true
    $result.AliasName = $AliasName
    $result.Directory = $runDir
    if ($Action -eq 'Logs') {
        $logPath = Join-Path $runDir $LogName.ToLowerInvariant()
        Receive-SftpFile -AliasName $AliasName -RemotePath ('/logs/' + $LogName.ToLowerInvariant()) -LocalPath $logPath
        return Get-ModLogAnalysis -Path $logPath
    }
    $inspectionDir = [IO.Directory]::CreateDirectory((Join-Path $runDir 'inspection')).FullName
    $inspection = Get-ServerInspection -AliasName $AliasName -Directory $inspectionDir -Project $project
    $result.Server = $inspection
    $exists = Test-SftpModDirectory -AliasName $AliasName
    $names = @(if ($exists) { Get-RemoteModNames -AliasName $AliasName })
    $result.ModDirectoryExists = $exists
    $result.FilesBefore = $names
    if ($Action -eq 'Inspect') { return [pscustomobject]$result }
    if (!$inspection.Compatible) { throw ($inspection.Issues -join ' ') }
    if (!$exists -and $Action -eq 'Rollback') { throw '远端缺少 /mods，无法核对恢复现场。' }
    if ($Action -ne 'Rollback' -and $names -match '\.jar\.[0-9a-f]{32}\.(old|part)$') {
        throw '检测到未清理的部署暂存件，请先核对原事务及备份。'
    }
    Assert-NoRenamedMod -Names $names -Directory $runDir -AliasName $AliasName
    if ($Action -eq 'Plan') {
        # Read the deployed files through the same identity checks used for backups.
        $result.Installed = @(if ($exists) {
            $inventory = Get-TransactionInventory $AliasName
            foreach ($name in $inventory.Values) {
                if (!$name.EndsWith('.jar')) { throw '远端出现未清理的暂存文件。' }
                $path = Join-Path $runDir $name
                Receive-SftpFile -AliasName $AliasName -RemotePath "/mods/$name" -LocalPath $path
                Get-TransactionJar $path
            }
        })
        $result.WouldChange = !(Test-TransactionSet $result.Installed @(Get-TransactionJar $jar))
        return [pscustomobject]$result
    }

    $backup = [IO.Directory]::CreateDirectory((Join-Path $runDir 'backup')).FullName
    Write-Host "本次操作的本地备份目录  $backup"
    if ($Action -eq 'Deploy') {
        # Freeze the verified output before any remote write. Builds in a separate
        # terminal can no longer change the bytes that will be sent.
        $release = Join-Path $runDir $project.JarName
        [IO.File]::Copy($jar,$release,$false)
        if ((Get-FileHash -LiteralPath $release -Algorithm SHA256).Hash -ne $sha) { throw 'JAR 已发生变化，发布中止。' }
        Assert-ModReleaseIdentity $project $release
        $result.Artifact = $release
        if (!$exists) {
            New-SftpModDirectory -AliasName $AliasName
            if (!(Test-SftpModDirectory -AliasName $AliasName)) { throw '无法确认 /mods 已建立。' }
            $result.ModDirectoryExists = $true
        }
        $result.Transaction = Invoke-ModTransaction -AliasName $AliasName -Project $project -ArtifactPath $release -Directory $backup
    } else {
        $result.Transaction = Restore-ModTransaction -AliasName $AliasName -Project $project -Directory $BackupDirectory -RecoveryDirectory $backup
    }
    return [pscustomobject]$result
} finally {
    if ($lock) { $lock.Dispose() }
}
