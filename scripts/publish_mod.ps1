#requires -Version 7.2
<#
.SYNOPSIS
Build and stage a licensed public release. Only -Publish writes to GitHub.
.DESCRIPTION
Use a new mod_version and docs/RELEASE-<version>.md. The local development
branch is never pushed. -Offline applies only to the Gradle build and probes.
#>
[CmdletBinding()]
param([switch]$Publish, [switch]$Offline)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/mod_artifact.ps1"
. "$PSScriptRoot/release_snapshot.ps1"
. "$PSScriptRoot/release_assets.ps1"
. "$PSScriptRoot/release_github.ps1"

function Invoke-ReleaseGit {
    & git @args
    if ($LASTEXITCODE) { throw "git $($args[0]) failed ($LASTEXITCODE)" }
}

$root = Split-Path -Parent $PSScriptRoot
$project = Get-ModProject -ProjectRoot $root
$version = $project.Version
$remote = 'https://github.com/fuyumiyahorou/the-ancient-souls.git'
$lock = $null
Push-Location -LiteralPath $root
try {
    $work = [IO.Directory]::CreateDirectory((Join-Path $root 'build/github_release')).FullName
    $lock = [IO.File]::Open((Join-Path $work '.publish.lock'),'OpenOrCreate','ReadWrite','None')
    $base = Invoke-ReleaseGit rev-parse --verify refs/remotes/origin/main
    if ($Publish) {
        $pushUrls = @(Invoke-ReleaseGit remote get-url --push --all origin)
        if ((Invoke-ReleaseGit remote get-url origin) -cne $remote -or
            $pushUrls.Count -ne 1 -or $pushUrls[0] -cne $remote) {
            throw 'Only the project HTTPS origin can be published.'
        }
        $cli = Get-Command gh -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
        if (!$cli -and $IsWindows) { $cli = "$env:ProgramFiles/GitHub CLI/gh.exe" }
        if (!$cli -or !(Test-Path -LiteralPath $cli -PathType Leaf)) { throw 'GitHub CLI is required for -Publish.' }
        & $cli auth status --active --hostname github.com *> $null
        if ($LASTEXITCODE) { throw 'Authenticate GitHub CLI for github.com first.' }
        if ((Invoke-ReleaseGit ls-remote origin refs/heads/main).Split()[0] -cne $base) {
            throw 'Remote main changed. Fetch and review upstream changes before publishing.'
        }
    }
    $baseTree = Invoke-ReleaseGit rev-parse "$base^{tree}"
    $snapshot = @{ ProjectRoot=$root; BaseCommit=$base; Version=$version }
    $tree = New-ReleaseSnapshot @snapshot
    if ($Publish) {
        $prior = (Invoke-ReleaseGit show "$($base):gradle.properties" | Select-String '^mod_version=').Line.Split('=')[1]
        if ([version]$version -lt [version]$prior) { throw 'Refusing to publish an older version.' }
        $tag = Invoke-ReleaseGit ls-remote origin "refs/tags/v$version"
        if ($tag -and ($tag.Split()[0] -cne $base -or $tree -cne $baseTree)) {
            throw "Existing v$version tag belongs to a different snapshot. Bump mod_version."
        }
    }
    $jar = Build-ModArtifact -Project $project -Offline:$Offline
    $destination = Join-Path $work ("v$version-" + [guid]::NewGuid().ToString('N'))
    $stage = New-ReleaseAssets -ProjectRoot $root -Version $version -JarPath $jar -Destination $destination
    Write-Host "Staged $($stage.AssetsPath) SHA256 $($stage.JarSha256)"
    if ($Publish) {
        $targets = (Get-Content gradle.properties | Select-String '^neo_test_versions=').Line.Split('=')[1]
        foreach ($target in $targets.Split(',')) {
            $test = Get-ModProject -ProjectRoot $root -TargetNeoForgeVersion $target
            $log = Test-DeploymentLoad $test $jar $stage.JarSha256 -Offline:$Offline
            Write-Host "NeoForge $target verified ($log)"
        }
    }
    if ((New-ReleaseSnapshot @snapshot) -cne $tree) { throw 'Release input changed during build. Run again.' }
    if (!$Publish) {
        Invoke-ReleaseGit diff --stat $base $tree | Out-Host
        return $stage
    }

    # Reuse the same commit after an interrupted upload. Never rewrite published history.
    $commit = $base
    if ($tree -cne $baseTree) {
        $commit = Invoke-ReleaseGit -c user.name=Fuyumiya -c user.email=fuyumiyahorou@users.noreply.github.com commit-tree $tree -p $base -m "远古之魂 $version"
        Invoke-ReleaseGit push origin "$($commit):refs/heads/main"
    }
    if ((Invoke-ReleaseGit ls-remote origin refs/heads/main).Split()[0] -cne $commit) { throw 'Remote main changed.' }
    $tracking = Invoke-ReleaseGit for-each-ref '--format=%(objectname)' refs/heads/github-main
    if ($tracking -ceq $base -and $tracking -cne $commit -and
            !(Invoke-ReleaseGit worktree list --porcelain | Where-Object { $_ -ceq 'branch refs/heads/github-main' })) {
        Invoke-ReleaseGit update-ref refs/heads/github-main $commit $base
    }
    Publish-GitHubRelease -Version $version -Commit $commit -Directory $destination
} finally {
    if ($lock) { $lock.Dispose() }
    Pop-Location
}
