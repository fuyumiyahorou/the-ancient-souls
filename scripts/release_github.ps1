#requires -Version 7.2
# Dot-source only. The caller has verified the staged build and pushed Commit to main.
function Publish-GitHubRelease {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][ValidatePattern('\A[0-9]+\.[0-9]+\.[0-9]+\z')][string]$Version,
        [Parameter(Mandatory)][ValidatePattern('\A[0-9a-fA-F]{40}\z')][string]$Commit,
        [Parameter(Mandatory)][string]$Directory
    )
    Set-StrictMode -Version 3
    $ErrorActionPreference = 'Stop'
    $repo = 'fuyumiyahorou/the-ancient-souls'
    $api = "repos/$repo"
    $tag = "v$Version"
    $title = "远古之魂 $tag"
    $Commit = $Commit.ToLowerInvariant()
    $notes = (Get-Content -LiteralPath (Join-Path $Directory 'notes.md') -Encoding utf8 -Raw) -replace '\r\n', "`n"
    if ([string]::IsNullOrWhiteSpace($notes)) { throw 'Empty release notes.' }

    $manifest = 'SHA256SUMS.txt'
    $required = @($manifest, "the_ancient_souls-$Version.jar", 'LICENSE.txt')
    $allowed = $required + "MATERIALS-$Version.md"
    $files = @{}
    $hashes = @{}
    $assets = Get-Item -LiteralPath (Join-Path $Directory 'assets') -Force
    if (!$assets.PSIsContainer -or $assets.LinkType) { throw 'Invalid assets directory.' }
    foreach ($file in Get-ChildItem -LiteralPath $assets.FullName -Force) {
        if ($file.Name -cnotin $allowed -or $file.PSIsContainer -or $file.LinkType -or !$file.Length) {
            throw "Invalid release asset $($file.Name)"
        }
        $files.Add($file.Name, $file)
        $hashes.Add($file.Name, (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant())
    }
    foreach ($name in $required) { if (!$files.ContainsKey($name)) { throw "Missing $name" } }
    $listed = @{}
    foreach ($line in Get-Content -LiteralPath $files[$manifest].FullName -Encoding utf8) {
        if ($line -cnotmatch '\A([0-9a-fA-F]{64})  (.+)\z' -or $Matches[2] -cnotin $files.Keys -or
            $Matches[2] -ceq $manifest -or $hashes[$Matches[2]] -ne $Matches[1]) { throw 'Invalid SHA256SUMS.txt.' }
        $listed.Add($Matches[2], $true)
    }
    if ($listed.Count -ne $files.Count - 1) { throw 'Incomplete SHA256SUMS.txt.' }

    $gh = Get-Command gh -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source
    if (!$gh) { $gh = (Get-Item -LiteralPath "$env:ProgramFiles/GitHub CLI/gh.exe").FullName }

    # Keep JSON out of the command line. gh handles authentication for the fixed host.
    function Invoke-TasReleaseApi([string]$Endpoint, [string]$Method = 'GET', [hashtable]$Body, [string]$File) {
        $info = [Diagnostics.ProcessStartInfo]::new($gh)
        $info.UseShellExecute = $false
        $info.CreateNoWindow = $true
        $info.Environment['GH_PROMPT_DISABLED'] = '1'
        $info.Environment['GH_NO_UPDATE_NOTIFIER'] = '1'
        $info.RedirectStandardOutput = $info.RedirectStandardError = $info.RedirectStandardInput = $true
        $info.StandardOutputEncoding = $info.StandardInputEncoding = [Text.UTF8Encoding]::new($false)
        $arguments = @('api', '--hostname', 'github.com', '--method', $Method, $Endpoint)
        if ($Body) { $arguments += '-H', 'Content-Type: application/json', '--input', '-' }
        if ($File) { $arguments += '--input', $File, '-H', 'Content-Type: application/octet-stream' }
        foreach ($argument in $arguments) { $info.ArgumentList.Add($argument) }
        $process = [Diagnostics.Process]::Start($info)
        try {
            $stdout = $process.StandardOutput.ReadToEndAsync()
            $stderr = $process.StandardError.ReadToEndAsync()
            if ($Body) { $process.StandardInput.Write(($Body | ConvertTo-Json -Compress)) }
            $process.StandardInput.Close()
            $process.WaitForExit()
            if ($process.ExitCode) {
                $status = [regex]::Match($stderr.Result, 'HTTP [0-9]{3}').Value
                throw "gh api $Method $Endpoint failed ($($process.ExitCode) $status)."
            }
            if ([string]::IsNullOrWhiteSpace($stdout.Result)) { throw "Empty API response for $Endpoint" }
            $stdout.Result | ConvertFrom-Json
        } finally { $process.Dispose() }
    }

    function Assert-TasReleaseTag([bool]$Required) {
        $refs = @(Invoke-TasReleaseApi "$api/git/matching-refs/tags/$tag" | Where-Object ref -CEQ "refs/tags/$tag")
        if (!$refs.Count -and !$Required) { return }
        if ($refs.Count -ne 1) { throw "Missing or ambiguous tag $tag" }
        $object = $refs[0].object
        if ($object.type -ceq 'tag' -and $object.sha -cmatch '\A[0-9a-f]{40}\z') {
            $object = (Invoke-TasReleaseApi "$api/git/tags/$($object.sha)").object
        }
        if ($object.type -cne 'commit' -or $object.sha -cne $Commit) { throw "Wrong commit for $tag" }
    }

    function Get-TasVerifiedAssets([bool]$Draft, [bool]$Complete) {
        $release = Invoke-TasReleaseApi "$api/releases/$releaseId"
        if ($release.id -ne $releaseId -or $release.author.id -ne $userId -or $release.draft -ne $Draft -or
            $release.prerelease -or $release.tag_name -cne $tag -or $release.target_commitish -cne $Commit -or
            ![string]::Equals($release.name, $title) -or ![string]::Equals(($release.body -replace '\r\n', "`n"), $notes)) {
            throw "Release identity, status or content differs for $tag"
        }
        $seen = @{}
        foreach ($asset in Invoke-TasReleaseApi "$api/releases/$releaseId/assets?per_page=100") {
            $name = $asset.name
            if ($name -cnotin $files.Keys -or $asset.state -cne 'uploaded' -or
                $asset.size -ne $files[$name].Length -or $asset.digest -cne "sha256:$($hashes[$name])") {
                throw "Unexpected or unverified asset $name"
            }
            $seen.Add($name, $true)
        }
        if ($Complete -and $seen.Count -ne $files.Count) { throw "Incomplete release $tag" }
        return $seen
    }

    $userId = [long](Invoke-TasReleaseApi 'user').id
    if ($userId -le 0) { throw 'No authenticated GitHub user.' }
    Assert-TasReleaseTag $false
    # Listing includes private drafts. A by-tag lookup alone can miss them.
    $releaseId = 0L
    for ($page = 1; ; $page++) {
        $batch = @(Invoke-TasReleaseApi "$api/releases?per_page=100&page=$page")
        foreach ($entry in $batch) {
            if ($entry.tag_name -cne $tag) { continue }
            if ($releaseId -or !$entry.draft -or $entry.author.id -ne $userId) { throw "Release $tag already exists." }
            $releaseId = [long]$entry.id
        }
        if ($batch.Count -lt 100) { break }
    }
    if (!$releaseId) {
        $releaseId = [long](Invoke-TasReleaseApi "$api/releases" POST @{
            tag_name = $tag; target_commitish = $Commit; name = $title; body = $notes; draft = $true
        }).id
    }
    if ($releaseId -le 0) { throw 'Invalid release id.' }
    $seen = Get-TasVerifiedAssets $true $false
    foreach ($name in $allowed) {
        if ($files.ContainsKey($name) -and !$seen.ContainsKey($name)) {
            $upload = "https://uploads.github.com/$api/releases/$releaseId/assets?name=$name"
            $null = Invoke-TasReleaseApi $upload POST -File $files[$name].FullName
        }
    }
    $null = Get-TasVerifiedAssets $true $true
    # GitHub may create the tag only when the draft is published. Never move an existing ref.
    Assert-TasReleaseTag $false
    $null = Invoke-TasReleaseApi "$api/releases/$releaseId" PATCH @{ draft = $false }
    $null = Get-TasVerifiedAssets $false $true
    Assert-TasReleaseTag $true
    return "https://github.com/$repo/releases/tag/$tag"
}
