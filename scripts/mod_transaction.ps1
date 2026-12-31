#requires -Version 7.2
# Dot-source after the jar reader and SFTP functions. Caller owns the stop check and deployment lock.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Get-TransactionVersion([string]$Name) {
    if ($Name -cnotmatch '\Athe_ancient_souls-([A-Za-z0-9][A-Za-z0-9._+-]{0,95})\.jar\z' -or
        $Name.Contains('..') -or $Name -cnotmatch '[A-Za-z0-9]\.jar\z') {
        throw "Unsafe or ambiguous mod filename: $Name"
    }
    return $Name.Substring('the_ancient_souls-'.Length, $Name.Length - 'the_ancient_souls-.jar'.Length)
}

function Get-TransactionPath([string]$Path, [bool]$Folder) {
    if (![IO.Path]::IsPathFullyQualified($Path)) { throw "An absolute path is required: $Path" }
    $item = Get-Item -LiteralPath $Path -Force -ErrorAction Stop
    if ($item.PSProvider.Name -ne 'FileSystem' -or $item.PSIsContainer -ne $Folder) { throw "Unexpected path: $Path" }
    $node = $item
    while ($null -ne $node) {
        if ($node.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Refusing link: $($node.FullName)" }
        $node = if ($node -is [IO.FileInfo]) { $node.Directory } else { $node.Parent }
    }
    return $item.FullName
}

function Get-TransactionJar([string]$Path) {
    $path = Get-TransactionPath $Path $false
    $name = [IO.Path]::GetFileName($path)
    $version = Get-TransactionVersion $name
    $identity = Get-ModJarIdentity -Path $path
    if ($identity.ModId -cne 'the_ancient_souls' -or $identity.Version -cne $version) {
        throw "Unexpected mod identity or version for $name"
    }
    return [pscustomobject]@{Name=$name; Version=$version; Sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash}
}

function Get-TransactionInventory([string]$AliasName) {
    $names = @{}
    foreach ($name in (Get-RemoteModNames -AliasName $AliasName)) {
        if ($name -isnot [string] -or $name -match '[/\\\x00-\x1f]' -or $name -in @('.','..','')) {
            throw "Remote listing contains a non-basename"
        }
        if ($name -notmatch '\Athe_ancient_souls') { continue }
        if ($name -match '\.jar\s*\z') {
            $null = Get-TransactionVersion $name
        } elseif ($name -cmatch '\A(.+\.jar)\.[0-9a-f]{32}\.(old|part)\z') {
            $null = Get-TransactionVersion $Matches[1]
        } else { continue }
        if ($names.ContainsKey($name)) { throw "Duplicate or case collision: $name" }
        $names[$name] = $name
    }
    return $names
}

function Test-TransactionSet([array]$Left, [array]$Right) {
    if ($Left.Count -ne $Right.Count) { return $false }
    foreach ($record in $Left) {
        if (!($Right.Where({$_.Name -ceq $record.Name -and $_.Sha256 -eq $record.Sha256}).Count)) { return $false }
    }
    return $true
}

function Assert-TransactionHash($Context, [string]$Name, [string]$Sha256) {
    $temp = Join-Path $Context.Directory ('.check-' + [guid]::NewGuid().ToString('N'))
    try {
        Receive-SftpFile -AliasName $Context.AliasName -RemotePath "/mods/$Name" -LocalPath $temp
        if ((Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash -ne $Sha256) {
            throw "Remote SHA256 mismatch for $Name"
        }
    } finally {
        if ([IO.File]::Exists($temp)) { Remove-Item -LiteralPath $temp -Force }
    }
}

function Assert-TransactionTarget($Context, [array]$Expected) {
    $inventory = Get-TransactionInventory $Context.AliasName
    $active = @($inventory.Values | Where-Object { $_.EndsWith('.jar') })
    if ($active.Count -ne $Expected.Count) { throw 'Remote mod count changed' }
    foreach ($record in $Expected) {
        if ($record.Name -cnotin $active) { throw "Missing active jar: $($record.Name)" }
        Assert-TransactionHash $Context $record.Name $record.Sha256
    }
}

function Move-TransactionJar($Context, [string]$From, [string]$To, [string]$Sha256) {
    $inventory = Get-TransactionInventory $Context.AliasName
    if ($inventory[$From] -cne $From -or $inventory.ContainsKey($To)) { throw "Refusing unsafe rename: $From -> $To" }
    # Record intent before issuing rename: a lost reply does not imply a failed rename.
    $Context.Moves.Push([pscustomobject]@{From=$From; To=$To; Sha256=$Sha256})
    Rename-SftpMod -AliasName $Context.AliasName -FromName $From -ToName $To
}

function Undo-TransactionMoves($Context) {
    foreach ($move in $Context.Moves) {
        $inventory = Get-TransactionInventory $Context.AliasName
        if (!$inventory.ContainsKey($move.From) -and $inventory[$move.To] -ceq $move.To) {
            Assert-TransactionHash $Context $move.To $move.Sha256
            try {
                Rename-SftpMod -AliasName $Context.AliasName -FromName $move.To -ToName $move.From
            } catch {
                # Reconcile a second lost reply by listing and hashing the restored path below.
            }
            $inventory = Get-TransactionInventory $Context.AliasName
        }
        if ($inventory.ContainsKey($move.To) -or $inventory[$move.From] -cne $move.From) {
            throw "Cannot confirm reverse rename: $($move.To) -> $($move.From)"
        }
        Assert-TransactionHash $Context $move.From $move.Sha256
    }
    Assert-TransactionTarget $Context $Context.Before
}

function Clear-TransactionStages($Context, [bool]$Committed) {
    $suffix = if ($Committed) { 'old' } else { 'part' }
    $records = if ($Committed) { $Context.Before } else { $Context.Uploads }
    foreach ($record in $records) {
        $name = "$($record.Name).$($Context.TransactionId).$suffix"
        try {
            $inventory = Get-TransactionInventory $Context.AliasName
            if ($inventory[$name] -ceq $name) {
                if ($Committed) { Assert-TransactionHash $Context $name $record.Sha256 }
                Remove-SftpStage -AliasName $Context.AliasName -Name $name
            }
        } catch {
            Write-Warning "Cleanup failed for /mods/$name. Check this stage separately. $_" -WarningAction Continue
        }
    }
}

function Assert-TransactionSource($Manifest, [string]$AliasName, $Project) {
    if ($Manifest -isnot [pscustomobject] -or $Manifest.Schema -ne 1 -or
        $Manifest.AliasName -isnot [string] -or $Manifest.AliasName -cne $AliasName -or
        $Manifest.TransactionId -isnot [string] -or $Manifest.ModId -isnot [string] -or
        $Manifest.ModId -cne $Project.ModId -or $Manifest.TransactionId -cnotmatch '\A[a-f0-9]{32}\z' -or
        $Manifest.MinecraftVersion -cne $Project.MinecraftVersion -or $Manifest.NeoForgeVersion -cne $Project.NeoForgeVersion) {
        throw 'Backup does not belong to this server alias, mod or game version'
    }
    foreach ($key in 'Before','After') {
        $seen = @{}
        if ($Manifest.$key -isnot [array]) { throw "Invalid manifest array: $key" }
        foreach ($record in $Manifest.$key) {
            if ($record.Name -isnot [string] -or $record.Version -isnot [string] -or $record.Sha256 -isnot [string] -or
                $record.Sha256 -notmatch '\A[a-f0-9]{64}\z' -or $record.Version -cne (Get-TransactionVersion $record.Name) -or
                $seen.ContainsKey($record.Name)) { throw "Invalid or duplicate manifest entry in $key" }
            $seen[$record.Name] = $true
        }
    }
}

function Assert-RecoveryTarget($Context, $Source, $Inventory) {
    if ((Test-TransactionSet $Context.Before $Source.After) -or (Test-TransactionSet $Context.Before $Source.Before)) { return }
    # A partially renamed target is admissible only with evidence from the original transaction.
    foreach ($record in $Context.Before) {
        if (!(($Source.Before + $Source.After).Where({ $_.Name -ceq $record.Name -and $_.Sha256 -eq $record.Sha256 }).Count)) {
            throw "Remote jar not in this transaction: $($record.Name)"
        }
    }
    $evidence = $false
    foreach ($record in $Source.Before) {
        $name = "$($record.Name).$($Source.TransactionId).old"
        if ($Inventory[$name] -ceq $name) {
            Assert-TransactionHash $Context $name $record.Sha256
            $evidence = $true
        } elseif (!$Context.Before.Where({ $_.Name -ceq $record.Name -and $_.Sha256 -eq $record.Sha256 }).Count) {
            throw "Missing evidence for interrupted transaction: $name"
        }
    }
    # A reverse deployment from an empty directory has no .old files. Its remaining
    # unpromoted uploads must all still exist and match the manifest.
    if (!$Source.Before.Count) {
        foreach ($record in $Source.After) {
            if ($Context.Before.Where({ $_.Name -ceq $record.Name -and $_.Sha256 -eq $record.Sha256 }).Count) { continue }
            $name = "$($record.Name).$($Source.TransactionId).part"
            if ($Inventory[$name] -cne $name) { throw "Missing evidence for interrupted transaction: $name" }
            Assert-TransactionHash $Context $name $record.Sha256
            $evidence = $true
        }
    }
    if (!$evidence) { throw 'Current mod set differs from backup target; refusing to overwrite' }
}

function Invoke-TransactionChange($Context, [hashtable]$Paths, $Source) {
    $directory = $Context.Directory
    $aliasName = $Context.AliasName
    $id = $Context.TransactionId
    $manifestPath = Join-Path $directory 'manifest.json'
    $checksumPath = Join-Path $directory 'manifest.sha256'
    if ((Test-Path -LiteralPath $manifestPath) -or (Test-Path -LiteralPath $checksumPath)) {
        throw "Transaction directory already used: $directory"
    }
    $inventory = Get-TransactionInventory $aliasName
    $Context.Before = @(foreach ($name in ($inventory.Values | Sort-Object -CaseSensitive)) {
        if (!$name.EndsWith('.jar')) { continue }
        $local = Join-Path $directory $name
        if (Test-Path -LiteralPath $local) { throw "Refusing to overwrite backup: $local" }
        Receive-SftpFile -AliasName $aliasName -RemotePath "/mods/$name" -LocalPath $local
        Get-TransactionJar $local
    })
    if ($null -ne $Source) { Assert-RecoveryTarget $Context $Source $inventory }
    $manifest = $Context | Select-Object Schema, AliasName, ModId, MinecraftVersion, NeoForgeVersion, TransactionId, Before, After
    $json = ConvertTo-Json -InputObject $manifest -Depth 6
    [IO.File]::WriteAllText($manifestPath, $json)
    [IO.File]::WriteAllText($checksumPath, (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash)
    $changed = !(Test-TransactionSet $Context.Before $Context.After)
    if ($changed) {
        try {
            foreach ($record in $Context.After) {
                $name = "$($record.Name).$id.part"
                if ($inventory.ContainsKey($name)) { throw "Remote stage already exists: $name" }
                $Context.Uploads.Add($record)
                Send-SftpFile -AliasName $aliasName -LocalPath $Paths[$record.Name] -RemotePath "/mods/$name"
                Assert-TransactionHash $Context $name $record.Sha256
            }
            Assert-TransactionTarget $Context $Context.Before
            foreach ($record in $Context.Before) {
                Move-TransactionJar $Context $record.Name "$($record.Name).$id.old" $record.Sha256
                Assert-TransactionHash $Context "$($record.Name).$id.old" $record.Sha256
            }
            foreach ($record in $Context.After) {
                Move-TransactionJar $Context "$($record.Name).$id.part" $record.Name $record.Sha256
            }
            Assert-TransactionTarget $Context $Context.After
        } catch {
            $reason = $_.Exception.Message
            try {
                Undo-TransactionMoves $Context
            } catch {
                throw "Failed: $reason. Rollback NOT confirmed: $_. Keep server stopped and retain /mods/*.$id.old and *.$id.part. Compare /mods against $manifestPath and run Restore-ModTransaction from this backup."
            }
            Clear-TransactionStages $Context $false
            throw "Failed: $reason. Original mod set verified. Backup: $directory"
        }
        Clear-TransactionStages $Context $true
    } else {
        Assert-TransactionTarget $Context $Context.After
    }
    return [pscustomobject]@{Changed=$changed; Directory=$directory; TransactionId=$id; Before=$Context.Before; After=$Context.After}
}

function New-TransactionContext([string]$AliasName, $Project, [string]$Directory) {
    if ($AliasName -cnotmatch '\A[A-Za-z0-9][A-Za-z0-9_.-]{0,126}\z' -or $Project.ModId -cne 'the_ancient_souls') {
        throw 'Invalid alias or mod ID'
    }
    return [pscustomobject]@{
        Schema=1; AliasName=$AliasName; ModId=$Project.ModId
        MinecraftVersion=$Project.MinecraftVersion; NeoForgeVersion=$Project.NeoForgeVersion
        TransactionId=[guid]::NewGuid().ToString('N')
        Directory=(Get-TransactionPath $Directory $true)
        Before=@(); After=@()
        Moves=[Collections.Generic.Stack[object]]::new()
        Uploads=[Collections.Generic.List[object]]::new()
    }
}

function Invoke-ModTransaction {
    [CmdletBinding()]
    param(
        [string]$AliasName='mc_fuyumiya',
        [Parameter(Mandatory)]$Project,
        [Parameter(Mandatory)][string]$ArtifactPath,
        [Parameter(Mandatory)][string]$Directory
    )
    $context = New-TransactionContext $AliasName $Project $Directory
    $jar = Get-TransactionJar $ArtifactPath
    if ($jar.Name -cne $Project.JarName -or $jar.Version -cne $Project.Version) { throw 'Artifact does not match project' }
    $context.After = @($jar)
    Invoke-TransactionChange $context @{ $jar.Name = $ArtifactPath } $null
}

function Restore-ModTransaction {
    [CmdletBinding()]
    param(
        [string]$AliasName='mc_fuyumiya',
        [Parameter(Mandatory)]$Project,
        [Parameter(Mandatory)][string]$Directory,
        [Parameter(Mandatory)][string]$RecoveryDirectory
    )
    $context = New-TransactionContext $AliasName $Project $RecoveryDirectory
    $directory = Get-TransactionPath $Directory $true
    $manifestPath = Get-TransactionPath (Join-Path $directory 'manifest.json') $false
    $checksumPath = Get-TransactionPath (Join-Path $directory 'manifest.sha256') $false
    if ([IO.File]::ReadAllText($checksumPath) -cne (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash) {
        throw 'Manifest checksum mismatch'
    }
    $source = ConvertFrom-Json -InputObject ([IO.File]::ReadAllText($manifestPath))
    Assert-TransactionSource $source $AliasName $Project
    $paths = @{}
    foreach ($record in $source.Before) {
        $path = Join-Path $directory $record.Name
        $jar = Get-TransactionJar $path
        if ($jar.Sha256 -ne $record.Sha256) { throw "Backup SHA256 mismatch for $($record.Name)" }
        $paths[$record.Name] = $path
    }
    $context.After = $source.Before
    Invoke-TransactionChange $context $paths $source
}
