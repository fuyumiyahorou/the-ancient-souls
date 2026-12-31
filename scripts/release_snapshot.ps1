#requires -Version 7.2
# Dot-source only. The caller owns all commits, ref updates and publication.
function New-ReleaseSnapshot {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$ProjectRoot,
        [Parameter(Mandatory)][ValidatePattern('\A[0-9a-fA-F]{40}\z')][string]$BaseCommit,
        [Parameter(Mandatory)][ValidatePattern('\A[0-9]+\.[0-9]+\.[0-9]+\z')][string]$Version
    )
    Set-StrictMode -Version Latest
    $ErrorActionPreference = 'Stop'
    if (![IO.Path]::IsPathFullyQualified($ProjectRoot)) { throw 'ProjectRoot must be absolute.' }
    $root = [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetFullPath($ProjectRoot))
    $indexPath = [IO.Path]::Combine([IO.Path]::GetTempPath(), "tas-$([guid]::NewGuid().ToString('N')).index")
    $gitPath = (Get-Command git -CommandType Application | Select-Object -First 1).Source

    # Child-only environment, literal NUL-delimited paths, no shell interpolation.
    function Invoke-SnapshotGit([string[]]$Arguments, [string]$Data = '') {
        $info = [Diagnostics.ProcessStartInfo]::new($gitPath)
        $info.WorkingDirectory = $root
        $info.UseShellExecute = $false
        $info.CreateNoWindow = $true
        $info.RedirectStandardInput = $info.RedirectStandardOutput = $info.RedirectStandardError = $true
        $info.StandardInputEncoding = $info.StandardOutputEncoding = $info.StandardErrorEncoding = [Text.UTF8Encoding]::new($false, $true)
        foreach ($key in 'GIT_DIR','GIT_COMMON_DIR','GIT_WORK_TREE','GIT_OBJECT_DIRECTORY','GIT_ALTERNATE_OBJECT_DIRECTORIES') {
            [void]$info.Environment.Remove($key)
        }
        $info.Environment['GIT_INDEX_FILE'] = $indexPath
        $info.Environment['GIT_NO_LAZY_FETCH'] = '1'
        foreach ($arg in @('--no-replace-objects','-c',"core.hooksPath=$indexPath.hooks",'-c','core.filemode=false','-c','core.splitIndex=false','-c','core.fsmonitor=false') + $Arguments) {
            $info.ArgumentList.Add($arg)
        }
        $proc = [Diagnostics.Process]::Start($info)
        try {
            $stdout = $proc.StandardOutput.ReadToEndAsync()
            $stderr = $proc.StandardError.ReadToEndAsync()
            if ($Data) { $proc.StandardInput.Write($Data) }
            $proc.StandardInput.Close()
            $proc.WaitForExit()
            if ($proc.ExitCode) { throw "git $($Arguments[0]) failed: $($stderr.GetAwaiter().GetResult())" }
            return $stdout.GetAwaiter().GetResult().TrimEnd([char[]]"`r`n")
        } finally { $proc.Dispose() }
    }

    $fixed = @('.gitattributes','.gitignore','LICENSE','TEMPLATE_LICENSE.txt','README.md',
        'build.gradle','settings.gradle','gradle.properties','gradlew','gradlew.bat',
        'gradle/wrapper/gradle-wrapper.jar','gradle/wrapper/gradle-wrapper.properties',
        'gradle/jei.json','gradle/optimizers.json',"docs/RELEASE-$Version.md")
    $optional = @("docs/MATERIALS-$Version.md","docs/ADVENTURE-RESEARCH-$Version.md",'docs/publishing.md','scripts/publish_mod.ps1',
        'scripts/release_assets.ps1','scripts/release_snapshot.ps1','scripts/release_github.ps1','scripts/test_release.ps1')
    $paths = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $dirs = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $image = '\.(?:png|jpe?g|gif|webp|avif|svg)$'
    $private = '(?:^|/)(?:build|dist|logs?|run|saves?|playerdata|region|backups?)/|(?:^|[./_-])(?:private|secrets?|credentials?|tokens?|passwords?|id_rsa|id_ed25519)(?:[./_-]|$)|(?:^|/)\.(?!github/|gitignore$|gitattributes$)|\.(?:pem|key|pfx|p12|jks|keystore|dat|mca)(?:\.|$)|试玩|实装全览'
    function Test-SnapshotSource([string]$Name) {
        return $Name -cmatch '^src/(?:main|generated|gameTest|backgroundClient|smokeClient|saveCheck|structureCheck)/(?:java/.+\.java|(?:resources|templates)/.+\.(?:json|png|mcmeta|toml|tsv|nbt|ogg|cfg|vsh|fsh|glsl|ttf|properties))$' -or
               $Name -cmatch '^art/(?:items|mobs|ui)/.+\.pixels$' -or
               $Name -cmatch '^\.github/workflows/[^/]+\.ya?ml$'
    }
    function Add-SnapshotPath([string]$Name, [bool]$Required = $false) {
        if ($paths.Contains($Name)) { return }
        if ($Name -match '[\\:\x00-\x1f<>|?*]|(?:^|/)\.{0,2}(?:/|$)|[ .](?:/|$)' -or $Name -match $private) {
            throw "Unsafe snapshot path: $Name"
        }
        $local = $root
        foreach ($part in $Name.Split('/')) {
            $local = [IO.Path]::Combine($local,$part)
            if ($dirs.Contains($local)) { continue }
            try { $attr = [IO.File]::GetAttributes($local) }
            catch [IO.FileNotFoundException], [IO.DirectoryNotFoundException] {
                if ($Required) { throw "Missing required snapshot file: $Name" }
                return
            }
            if ($attr -band [IO.FileAttributes]::ReparsePoint) { throw "Snapshot cannot include a link: $Name" }
            if ($attr -band [IO.FileAttributes]::Directory) { [void]$dirs.Add($local) }
        }
        if ($dirs.Contains($local)) { throw "Expected file: $Name" }
        if ($Name -match '\.(?:ps1|properties|ya?ml|json|gradle|md|toml|java)$' -and
            [IO.File]::ReadAllText($local) -match '(?im)-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----|(?:gh[pousr]_|github_pat_)[a-zA-Z0-9_]{30,}|^\s*[\w.-]*(?:password|api[_-]?key|access[_-]?token|client[_-]?secret)\s*[:=]\s*["'']?[a-z0-9_+/.-]{6,}') {
            throw "Possible embedded credential in $Name"
        }
        [void]$paths.Add($Name)
    }

    try {
        if ((Invoke-SnapshotGit @('rev-parse','--show-prefix')) -or
            (Invoke-SnapshotGit @('cat-file','-t',$BaseCommit)) -cne 'commit') { throw 'Expected a Git project root and commit SHA.' }
        $upstream = Invoke-SnapshotGit @('for-each-ref','--format=%(objectname)','refs/remotes/origin/main')
        if ($upstream -and $upstream -ne $BaseCommit) { throw 'BaseCommit does not match origin/main.' }
        # The worktree's administrative directory is writable wherever Git can write objects.
        $indexPath = [IO.Path]::Combine((Invoke-SnapshotGit @('rev-parse','--absolute-git-dir')), [IO.Path]::GetFileName($indexPath))
        $null = Invoke-SnapshotGit @('read-tree',$BaseCommit)
        foreach ($name in $fixed) { Add-SnapshotPath $name $true }
        foreach ($name in $optional) { Add-SnapshotPath $name }
        # Only local artwork can extend the public docs list. Decode escapes before checking boundaries.
        $readme = [IO.File]::ReadAllText([IO.Path]::Combine($root,'README.md'))
        $pattern = '(?is)!\[[^\]]*\]\(\s*(?:<([^>]+)>|([^\s)]+))|<img\b[^>]*?\bsrc\s*=\s*(?:"([^"]+)"|''([^'']+)''|([^\s>]+))'
        foreach ($ref in [regex]::Matches($readme,'!\[([^\]]*)\]\[([^\]]*)\]')) {
            $id = [regex]::Escape(($ref.Groups[2].Value ? $ref.Groups[2].Value : $ref.Groups[1].Value))
            if ($readme -notmatch "(?im)^\s*\[$id\]:\s*(?:<([^>]+)>|(\S+))") { throw "Unknown README image reference: $id" }
            $readme += "`n![](<$($Matches[1])$($Matches[2])>)"
        }
        foreach ($match in [regex]::Matches($readme,$pattern)) {
            $url = [Net.WebUtility]::HtmlDecode(($match.Groups[1..5].Value -join ''))
            if ($url -match '^https?://') { continue }
            $name = [Uri]::UnescapeDataString(($url -split '[?#]',2)[0]) -replace '^\./',''
            if ($name -notmatch $image -or $name -cnotmatch '^(?:docs/|src/[^/]+/resources/|art/)') {
                throw "Invalid local README image: $name"
            }
            Add-SnapshotPath $name $true
        }

        $basePaths = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        foreach ($entry in (Invoke-SnapshotGit @('ls-files','--stage','-z')).Split([char]0,[StringSplitOptions]::RemoveEmptyEntries)) {
            if ($entry -cnotmatch '\A100(?:644|755) [0-9a-f]+ 0\t(.+)\z') { throw 'Public tree contains a link, gitlink or unsupported index entry.' }
            $name = $Matches[1]
            if ($name -cnotin $fixed -and $name -cnotmatch '^(?:tools|docs|scripts)/' -and !(Test-SnapshotSource $name)) {
                throw "Unexpected file in public baseline: $name"
            }
            [void]$basePaths.Add($name)
            Add-SnapshotPath $name
        }
        $newFiles = Invoke-SnapshotGit @('ls-files','--others','--exclude-standard','-z','--','src','art','.github/workflows')
        foreach ($name in $newFiles.Split([char]0,[StringSplitOptions]::RemoveEmptyEntries)) {
            if ((Test-SnapshotSource $name) -and $name -notmatch $private) { Add-SnapshotPath $name }
        }

        $deleted = @($basePaths | Where-Object { !$paths.Contains($_) })
        if ($deleted.Count) { $null = Invoke-SnapshotGit @('update-index','--force-remove','-z','--stdin') (($deleted -join "`0")+"`0") }
        $null = Invoke-SnapshotGit @('update-index','--add','-z','--stdin') (($paths -join "`0")+"`0")
        $null = Invoke-SnapshotGit @('update-index','--chmod=+x','--','gradlew')
        foreach ($entry in (Invoke-SnapshotGit @('ls-files','--stage','-z')).Split([char]0,[StringSplitOptions]::RemoveEmptyEntries)) {
            if ($entry -cnotmatch '\A100(?:644|755) [0-9a-f]+ 0\t(.+)\z' -or !$paths.Remove($Matches[1])) {
                throw 'Unexpected path or mode in snapshot.'
            }
        }
        if ($paths.Count) { throw 'Some release paths are missing from the temporary index.' }
        $tree = Invoke-SnapshotGit @('write-tree')
        if ($tree -cnotmatch '\A[0-9a-f]{40}\z') { throw 'Invalid tree ID.' }
        return $tree
    } finally {
        [IO.File]::Delete("$indexPath.lock")
        [IO.File]::Delete($indexPath)
    }
}
