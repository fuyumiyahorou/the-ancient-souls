#Requires -Version 7.2
# Dot-source only. All remote operations are single, non-interactive OpenSSH SFTP requests.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Get-ModSftpIdentity {
    param([string]$Name)

    # Captures the actual jar identity, including the version. Never infer it by splitting on '-'.
    $pattern = '\A(?<jar>the_ancient_souls-[A-Za-z0-9](?:[A-Za-z0-9._+-]{0,94}[A-Za-z0-9])?\.jar)(?:\.[0-9a-f]{32}\.(?<stage>part|old))?\z'
    $identity = [regex]::Match($Name, $pattern)
    if (!$identity.Success -or $Name.Contains('..')) {
        throw 'Invalid project mod filename.'
    }
    return $identity
}

function Invoke-ModSftpBatch {
    param(
        [Parameter(Mandatory)][string]$AliasName,
        [Parameter(Mandatory)][ValidateSet('Root','List','Create','Get','Put','Rename','Remove')][string]$Operation,
        [string]$RemotePath,
        [string]$Destination,
        [string]$WorkingDirectory = [Environment]::SystemDirectory,
        [string]$LocalName
    )

    if ($AliasName -cnotmatch '\A[A-Za-z][A-Za-z0-9_-]{0,63}\z') {
        throw 'Invalid SSH alias.'
    }
    if ($Operation -eq 'Get' -and $LocalName -cnotmatch '\Atas_[0-9a-f]{32}\.tmp\z') {
        throw 'Invalid transfer filename.'
    }

    # Keep validation here too: dot-sourcing must not expose an unrestricted batch runner.
    $command = switch ($Operation) {
        'Root'   { 'ls -1 /' }
        'List'   { 'ls -1a /mods/' }
        'Create' { 'mkdir /mods' }
        'Get' {
            if ($RemotePath -cnotmatch '\A/(?:unix_args\.txt|logs/(?:latest|debug)\.log)\z') {
                if (!$RemotePath.StartsWith('/mods/', [StringComparison]::Ordinal)) {
                    throw 'Invalid download path.'
                }
                $name = $RemotePath.Substring(6)
                if (!$name.EndsWith('.jar', [StringComparison]::OrdinalIgnoreCase)) {
                    $null = Get-ModSftpIdentity -Name $name
                }
                if ($name -cmatch '[/\\*?"\p{Cc}\p{Zl}\p{Zp}]' -or [Text.Encoding]::UTF8.GetByteCount($name) -gt 255) {
                    throw 'Unsafe download filename.'
                }
            }
            # Quoting the whole source makes OpenSSH escape glob brackets literally, and
            # keeps spaces, apostrophes and '#' inside one argument. Never double-escape it.
            'get "' + $RemotePath + '" ' + $LocalName
        }
        'Put' {
            if (!$RemotePath.StartsWith('/mods/', [StringComparison]::Ordinal)) {
                throw 'Invalid upload path.'
            }
            $file = Get-ModSftpIdentity -Name $RemotePath.Substring(6)
            if ($file.Groups['stage'].Value -cne 'part') { throw 'Upload requires a .part stage.' }
            if (!$file.Groups['jar'].Value.Equals($LocalName, [StringComparison]::Ordinal) -and
                    $LocalName -cnotmatch '\Atas_[0-9a-f]{32}\.tmp\z') {
                throw 'Invalid upload filename.'
            }
            'put ' + $LocalName + ' ' + $RemotePath
        }
        'Rename' {
            $from = Get-ModSftpIdentity -Name $RemotePath
            $to = Get-ModSftpIdentity -Name $Destination
            if (!$from.Groups['jar'].Value.Equals($to.Groups['jar'].Value, [StringComparison]::Ordinal) -or
                    $from.Groups['stage'].Success -eq $to.Groups['stage'].Success) {
                throw 'Rename requires one jar and its own stage.'
            }
            # OpenSSH otherwise prefers posix-rename, which can replace an existing target.
            # Force the standard SFTP rename request. An unsupported -l must fail closed.
            'rename -l /mods/' + $RemotePath + ' /mods/' + $Destination
        }
        'Remove' {
            $file = Get-ModSftpIdentity -Name $RemotePath
            if (!$file.Groups['stage'].Success) { throw 'Only staged files can be removed.' }
            'rm /mods/' + $RemotePath
        }
    }

    $process = [Diagnostics.Process]::new()
    $started = $false
    try {
        $bin = [IO.Path]::Combine([Environment]::SystemDirectory, 'OpenSSH')
        $start = $process.StartInfo
        $start.FileName = [IO.Path]::Combine($bin, 'sftp.exe')
        $start.WorkingDirectory = $WorkingDirectory
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.RedirectStandardInput = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        $start.StandardInputEncoding = [Text.UTF8Encoding]::new($false, $true)
        $start.StandardOutputEncoding = [Text.UTF8Encoding]::new($false, $true)
        $start.StandardErrorEncoding = [Text.UTF8Encoding]::new($false)
        foreach ($argument in @(
            '-S', [IO.Path]::Combine($bin, 'ssh.exe'), '-b', '-',
            '-oBatchMode=yes', '-oStrictHostKeyChecking=yes', '-oUpdateHostKeys=no',
            '-oConnectTimeout=15', '-oConnectionAttempts=1', '-oServerAliveInterval=15',
            '-oServerAliveCountMax=2', '-oClearAllForwardings=yes', '-oPermitLocalCommand=no', $AliasName
        )) {
            $start.ArgumentList.Add($argument)
        }

        $started = $process.Start()
        if (!$started) { throw 'SFTP launch failed.' }
        $stdout = $process.StandardOutput.ReadToEndAsync()
        $stderr = $process.StandardError.ReadToEndAsync()
        $process.StandardInput.Write($command + [char]10)
        $process.StandardInput.Close()
        if (!$process.WaitForExit(300000)) { throw 'SFTP timed out.' }
        $output = $stdout.GetAwaiter().GetResult()
        $diagnostic = $stderr.GetAwaiter().GetResult()
        $code = $process.ExitCode
    }
    catch {
        # Process and transport exceptions can include local paths or connection details.
        throw [InvalidOperationException]::new('Unable to complete the SFTP request.')
    }
    finally {
        try {
            if ($started -and !$process.HasExited) { $process.Kill($true) }
        }
        finally { $process.Dispose() }
    }

    if ($code -ne 0) {
        if ($Operation -eq 'Get' -and $code -eq 1) {
            $escaped = [regex]::Escape($RemotePath)
            $missing = '(?m)^(?:File "' + $escaped + '" not found\.|(?:stat|open) remote "?' + $escaped + '"?: No such file(?: or directory)?\.?)\r?$'
            if ($diagnostic -cmatch $missing) {
                throw [IO.FileNotFoundException]::new('The requested remote file was not found.')
            }
        }
        throw [InvalidOperationException]::new("SFTP $Operation failed (exit $code).")
    }
    if ($Operation -in 'Root','List') { return $output }
}

function Test-SftpModDirectory {
    param([Parameter(Mandatory)][string]$AliasName)
    $listing = Invoke-ModSftpBatch -AliasName $AliasName -Operation Root
    foreach ($line in ($listing -split '\r?\n')) {
        if ($line -cmatch '\A/?mods\z') { return $true }
    }
    return $false
}

function New-SftpModDirectory {
    param([Parameter(Mandatory)][string]$AliasName)
    Invoke-ModSftpBatch -AliasName $AliasName -Operation Create
}

function Get-RemoteModNames {
    param([Parameter(Mandatory)][string]$AliasName)

    $listing = Invoke-ModSftpBatch -AliasName $AliasName -Operation List
    foreach ($line in ($listing -split '\r?\n')) {
        # Do not trim, tokenize by whitespace, or merge stderr with this listing.
        if ($line -match '^(?:sftp>|Connected to |Fetching |Uploading |Couldn''t |Remote working directory: |ls: |ssh: |Warning: )') {
            continue
        }
        $name = if ($line.StartsWith('/mods/', [StringComparison]::Ordinal)) { $line.Substring(6) } else { $line }
        if ($name -match '[/\\\p{Cc}\p{Zl}\p{Zp}]') { continue }
        # Preserve odd project names verbatim so the caller can reject e.g. a trailing space.
        if ($name -match '\.jar\s*\z' -or
                $name -match '\Athe_ancient_souls.*\.jar\.[0-9a-f]{32}\.(?:part|old)\z') {
            $name
        }
    }
}

function Invoke-ModSftpTransfer {
    param(
        [string]$AliasName, [string]$RemotePath, [string]$LocalPath,
        [ValidateSet('Get','Put')][string]$Operation
    )

    # Only safe ASCII basenames enter batch input. .NET handles the user's actual
    # absolute Windows path, including non-ASCII directory names and bracket characters.
    if ($LocalPath -cnotmatch '\A[A-Za-z]:[\\/][^:\p{Cc}]+\z') { throw 'Expected an absolute local file path.' }
    $full = [IO.Path]::GetFullPath($LocalPath)
    $directory = [IO.Path]::GetDirectoryName($full)
    if (![IO.Directory]::Exists($directory) -or [IO.Directory]::Exists($full)) {
        throw 'Invalid local file destination.'
    }
    $leaf = [IO.Path]::GetFileName($full)
    if ($Operation -eq 'Put' -and $RemotePath.StartsWith('/mods/' + $leaf + '.', [StringComparison]::Ordinal)) {
        # The verified jar can be uploaded directly, even from a read-only backup.
        if (![IO.File]::Exists($full)) { throw 'Upload source is missing.' }
        Invoke-ModSftpBatch -AliasName $AliasName -Operation Put -RemotePath $RemotePath -WorkingDirectory $directory -LocalName $leaf
        return
    }
    $temporary = 'tas_' + [Guid]::NewGuid().ToString('N') + '.tmp'
    $scratch = [IO.Path]::Combine($directory, $temporary)
    if ([IO.File]::Exists($scratch) -or [IO.Directory]::Exists($scratch)) { throw 'Local staging conflict.' }
    try {
        if ($Operation -eq 'Put') { [IO.File]::Copy($full, $scratch, $false) }
        Invoke-ModSftpBatch -AliasName $AliasName -Operation $Operation -RemotePath $RemotePath -WorkingDirectory $directory -LocalName $temporary
        if ($Operation -eq 'Get') {
            if (![IO.File]::Exists($scratch)) { throw 'SFTP did not produce a local file.' }
            [IO.File]::Move($scratch, $full, $true)
        }
    }
    finally {
        if ([IO.File]::Exists($scratch)) { [IO.File]::Delete($scratch) }
    }
}

function Receive-SftpFile {
    param([Parameter(Mandatory)][string]$AliasName, [Parameter(Mandatory)][string]$RemotePath, [Parameter(Mandatory)][string]$LocalPath)
    Invoke-ModSftpTransfer -AliasName $AliasName -RemotePath $RemotePath -LocalPath $LocalPath -Operation Get
}

function Send-SftpFile {
    param([Parameter(Mandatory)][string]$AliasName, [Parameter(Mandatory)][string]$RemotePath, [Parameter(Mandatory)][string]$LocalPath)
    Invoke-ModSftpTransfer -AliasName $AliasName -RemotePath $RemotePath -LocalPath $LocalPath -Operation Put
}

function Rename-SftpMod {
    param([Parameter(Mandatory)][string]$AliasName, [Parameter(Mandatory)][string]$FromName, [Parameter(Mandatory)][string]$ToName)
    Invoke-ModSftpBatch -AliasName $AliasName -Operation Rename -RemotePath $FromName -Destination $ToName
}

function Remove-SftpStage {
    param([Parameter(Mandatory)][string]$AliasName, [Parameter(Mandatory)][string]$Name)
    Invoke-ModSftpBatch -AliasName $AliasName -Operation Remove -RemotePath $Name
}
