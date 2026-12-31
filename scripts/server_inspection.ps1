#requires -Version 7.2
# Dot-source alongside the transport functions. Never echo arbitrary arguments or log messages.
Set-StrictMode -Version Latest

function New-InspectionEvidence {
    return @{
        Minecraft = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        NeoForge = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        Invalid = [Collections.Generic.HashSet[string]]::new()
    }
}

function Add-InspectionArguments {
    param([hashtable]$Evidence, [string]$Text, [switch]$Log)
    # The launcher's logged argument list is comma-delimited. unix_args.txt uses Java argfile syntax.
    if (!$Log) {
        $Text = $Text -replace '(?m)(?:^|[ \t])#[^\r\n]*', ''
    }
    $version = '[0-9]{1,3}(?:\.[0-9]{1,6}){1,3}(?:-(?:beta|alpha|pre|rc)(?:[.-]?[0-9]+)?)?'
    $separator = if ($Log) { '(?:,\s*|=|\s+)' } else { '(?:=|\s+)' }
    $token = if ($Log) { '[^,\]\s]+' } else { '\S+' }
    $pattern = '(?:^|[\s\[,])["'']?--fml\.(?<kind>mcVersion|neoForgeVersion)["'']?(?=[\s,=\]]|$)(?:' +
        $separator + '(?<value>' + $token + '))?'
    foreach ($flag in [regex]::Matches($Text, $pattern)) {
        $name = if ($flag.Groups['kind'].Value -ceq 'mcVersion') { 'Minecraft' } else { 'NeoForge' }
        $value = $flag.Groups['value'].Value
        if ($value -match '^([''"])(.+)\1$') { $value = $Matches[2] }
        if ($value -cmatch "^$version$") { [void]$Evidence[$name].Add($value) }
        else { [void]$Evidence.Invalid.Add($name) }
    }
    if ($Log) { return }

    # Accept only explicit Maven coordinates for the server/NeoForge jars. Never infer MC from
    # NeoForm's build timestamp or assume that the NeoForge major implies a Minecraft version.
    $paths = $Text.Replace('\','/')
    $prefix = '(?:^|[/:=,\s;"''])'
    $end = '\.jar(?=$|[:,;\s"''])'
    $forge = $prefix + 'net/neoforged/neoforge/(?<dir>' + $version + ')/neoforge-(?<jar>' +
        $version + ')(?:-universal|-server|-client)?' + $end
    $mc = '(?<v>[0-9]{1,3}\.[0-9]{1,3}(?:\.[0-9]{1,3})?)(?:-[0-9]{8}\.[0-9]{6})?'
    $server = $prefix + 'net/minecraft/server/' + $mc + '/server-' + $mc + '(?:-srg|-extra|-slim)?' + $end
    foreach ($jar in [regex]::Matches($paths, $forge)) {
        [void]$Evidence.NeoForge.Add($jar.Groups['dir'].Value)
        [void]$Evidence.NeoForge.Add($jar.Groups['jar'].Value)
    }
    foreach ($jar in [regex]::Matches($paths, $server)) {
        foreach ($part in $jar.Groups['v'].Captures) { [void]$Evidence.Minecraft.Add($part.Value) }
    }
}

function Get-ModLogAnalysis {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$Path)
    if (![IO.Path]::IsPathFullyQualified($Path) -or ![IO.File]::Exists($Path)) {
        throw '日志必须为现有本地文件的绝对路径。'
    }
    $versions = New-InspectionEvidence
    $java = [Collections.Generic.HashSet[string]]::new()
    $notes = [Collections.Generic.HashSet[string]]::new()
    $errors = $warnings = $lag = 0
    $state = 'Unknown'
    $save = 'Unknown'
    $offline = $whitelist = $blacklist = $null
    $header = [regex]'^(?:\[[^\]]+\]\s*)?\[(?:[^\]]*/)?(?<level>ERROR|FATAL|WARN|WARNING|INFO|DEBUG|TRACE)\]\s*(?:\[[^\]]*\])?\s*:?\s*(?<body>.*)$'
    $number = '[0-9]{1,3}(?:\.[0-9]{1,6}){1,3}(?:-(?:alpha|beta|pre|rc)(?:[.-]?[0-9]+)?)?'
    $forgeLine = "^NeoForge mod loading, version ($number), for MC ($number)(?:\s|$)"
    $serverLine = "^Starting minecraft server version ($number)\s*$"
    $listLine = "^\s*(Minecraft|NeoForge)\s+($number)\s+\((minecraft|neoforge)\)\s*$"
    # Stream log files in UTF-8. The server may still be writing a locally supplied log.
    foreach ($line in [IO.File]::ReadLines($Path, [Text.Encoding]::UTF8)) {
        $entry = $header.Match($line)
        if ($entry.Success) {
            $level = $entry.Groups['level'].Value
            if ($level -in 'FATAL','ERROR') { $errors++ }
            if ($level -in 'WARN','WARNING') { $warnings++ }
            $body = $entry.Groups['body'].Value
        } elseif ($line -match '^\s*(?:Minecraft\s+[0-9]|NeoForge\s+[0-9]|Caused by:|(?:java|net|org)\.[\w.]+(?:Exception|Error)\b)') {
            $body = $line.Trim()
        } else { continue }
        if ($body -match '^(?:\[[^\]]*\]\s*)?(?:\[CHAT\]|<[^>]+>|\[Server\]\s)') { continue }

        if ($body -match $forgeLine) {
            [void]$versions.NeoForge.Add($Matches[1])
            [void]$versions.Minecraft.Add($Matches[2])
        } elseif ($body -match $serverLine) {
            [void]$versions.Minecraft.Add($Matches[1])
            $state = 'Starting'
        } elseif ($body -match $listLine) {
            if ($Matches[1] -eq $Matches[3]) { [void]$versions[$Matches[1]].Add($Matches[2]) }
        } elseif ($body -match '^ModLauncher running:\s*args\s*\[') {
            Add-InspectionArguments -Evidence $versions -Text $body -Log
            $state = 'Starting'
        } elseif ($body -match '^(?:ModLauncher \S+ starting:\s*java version |JVM identified as .*\bVM |Java version[: ]+)([0-9]{1,3}(?:\.[0-9]{1,6}){0,3})(?=[+_\s-]|$)') {
            [void]$java.Add($Matches[1])
        }

        if ($body -match '^Done \([\d.,]+s\)!') { $state = 'Running' }
        elseif ($body -match '^Server empty\b.*\bpausing\b') { $state = 'Paused' }
        elseif ($body -match '^(?:Resuming server\b|\S+ joined the game$)') { $state = 'Running' }
        elseif ($state -ne 'Failed' -and $body -match '^Stopping (?:the )?server\b') { $state = 'Stopping' }
        elseif ($state -ne 'Failed' -and $body -match '^(?:Server stopped|Shutdown complete|Server shutdown complete)\b') { $state = 'Stopped' }

        if ($body -match '^(?:Failed to start (?:the )?(?:minecraft )?server|Encountered an unexpected exception|Exception in server tick loop|Fatal error during mod loading|Failed to complete lifecycle event|\*+ FAILED TO BIND TO PORT|You need to agree to the EULA)') {
            $state = 'Failed'
            [void]$notes.Add('启动或服务器主循环失败')
        }
        if ($body -match 'OutOfMemoryError|Java heap space|GC overhead limit exceeded|Could not reserve enough space') {
            [void]$notes.Add('内存不足或堆分配失败')
        }
        if ($body -match 'Missing or unsupported mandatory dependencies|Missing mandatory dependencies|MissingModsException|requires .+ (?:or above|or later)|(?:ModLoading|LoadingFailed)Exception|NoClassDefFoundError') {
            [void]$notes.Add('模组加载或依赖异常')
        }
        if ($body -match 'UnsupportedClassVersionError|Unsupported class file major version|incompatible mod set|version mismatch|incompatible.*version') {
            [void]$notes.Add('Java 或模组版本冲突')
        }
        if ($body -match 'Mixin apply failed|MixinTransformerError|InvalidMixinException|MixinApplyError') {
            [void]$notes.Add('Mixin 应用失败')
        }
        if ($body -match 'UnknownHostException|SocketTimeoutException|ConnectException|Connection timed out') {
            [void]$notes.Add('网络连接或域名解析异常')
        }
        if ($body -match '^Can.t keep up!|^A single server tick took') { $lag++ }
        if ($body -match '^Saving worlds\b|^Saving chunks for level') { $save = 'Saving' }
        if ($body -match '^ThreadedAnvilChunkStorage:\s*All dimensions are saved|^Saved the game\b') { $save = 'Saved' }
        if ($body -match '(?:Failed|Could not|Couldn.t) (?:to )?(?:save|write) (?:the )?(?:world|chunk|level|player)|No space left on device') {
            $save = 'Failed'
            [void]$notes.Add('世界保存失败或存储空间不足')
        }
        if ($body -match '^\**\s*SERVER IS RUNNING IN OFFLINE/INSECURE MODE|^online-mode\s*=\s*false\b') { $offline = $true }
        if ($body -match '^online-mode\s*=\s*true\b') { $offline = $false }
        if ($body -match '^(?:Turned on the whitelist|white-?list\s*=\s*true|Whitelist (?:is )?enabled)\b') { $whitelist = $true }
        if ($body -match '^(?:Turned off the whitelist|white-?list\s*=\s*false|Whitelist (?:is )?disabled)\b') { $whitelist = $false }
        if ($body -match '^(?:black-?list\s*=\s*true|Blacklist (?:is )?enabled)\b') { $blacklist = $true }
        if ($body -match '^(?:black-?list\s*=\s*false|Blacklist (?:is )?disabled)\b') { $blacklist = $false }
    }

    $mc = if ($versions.Minecraft.Count -eq 1) { @($versions.Minecraft)[0] }
    $neo = if ($versions.NeoForge.Count -eq 1) { @($versions.NeoForge)[0] }
    $javaMajors = @($java | ForEach-Object { $_.Split('.')[0] } | Sort-Object -Unique)
    $jvm = if ($javaMajors.Count -eq 1) { $java | Sort-Object Length -Descending | Select-Object -First 1 }
    $conflict = $versions.Minecraft.Count -gt 1 -or $versions.NeoForge.Count -gt 1 -or
        $versions.Invalid.Count -gt 0 -or $javaMajors.Count -gt 1
    if ($conflict) { [void]$notes.Add('日志中的版本证据冲突或参数无效') }
    if ($lag) { [void]$notes.Add("检测到 $lag 次服务器延迟") }
    if ($offline) { [void]$notes.Add('离线模式，服务器不校验玩家身份') }
    [pscustomobject]@{
        MinecraftVersion = $mc
        NeoForgeVersion = $neo
        JavaVersion = $jvm
        LogPath = $Path
        VersionConflict = $conflict
        LastState = $state
        ErrorCount = $errors
        WarningCount = $warnings
        LagCount = $lag
        WorldSave = $save
        OfflineMode = $offline
        Whitelist = $whitelist
        Blacklist = $blacklist
        Diagnostics = [string[]]@($notes)
    }
}

function Get-ServerInspection {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$AliasName,
        [Parameter(Mandatory)][string]$Directory,
        [Parameter(Mandatory)][object]$Project
    )
    if (![IO.Path]::IsPathFullyQualified($Directory) -or ![IO.Directory]::Exists($Directory) -or
        ([IO.File]::GetAttributes($Directory) -band [IO.FileAttributes]::ReparsePoint) -or
        [IO.Directory]::GetFileSystemEntries($Directory).Length -ne 0) {
        throw '检查目录必须是独立、现有且为空的本地绝对目录。'
    }
    $target = [string]$Project.MinecraftVersion
    $minimum = [string]$Project.NeoForgeVersion
    $stable = '^(?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,5})$'
    if ($target -notmatch '^[0-9]{1,3}\.[0-9]{1,3}(?:\.[0-9]{1,3})?$' -or $minimum -notmatch $stable) {
        throw '工程缺少明确的 Minecraft 版本或稳定 NeoForge 最低版本。'
    }
    $argumentsPath = [IO.Path]::Combine($Directory, 'unix_args.txt')
    $logPath = [IO.Path]::Combine($Directory, 'latest.log')
    $issues = [Collections.Generic.List[string]]::new()
    $notes = [Collections.Generic.List[string]]::new()
    $versions = New-InspectionEvidence
    try {
        $null = Receive-SftpFile -AliasName $AliasName -RemotePath '/unix_args.txt' -LocalPath $argumentsPath
        Add-InspectionArguments -Evidence $versions -Text ([IO.File]::ReadAllText($argumentsPath))
    } catch [IO.FileNotFoundException] {
        $issues.Add('缺少 unix_args.txt，无法确认启动参数。')
    }

    $mc = if ($versions.Minecraft.Count -eq 1) { @($versions.Minecraft)[0] }
    $neo = if ($versions.NeoForge.Count -eq 1) { @($versions.NeoForge)[0] }
    foreach ($key in 'Minecraft','NeoForge') {
        if ($versions[$key].Count -ne 1 -or $versions.Invalid.Contains($key)) {
            $issues.Add("启动参数的 $key 版本缺失、冲突或无效。")
        }
    }
    if ($mc -and $mc -cne $target) { $issues.Add("Minecraft $mc 与工程要求 $target 不一致。") }
    if ($neo) {
        $required = [version]$minimum
        if ($neo -notmatch $stable -or ([version]$neo).Major -ne $required.Major -or
            ([version]$neo).Minor -ne $required.Minor -or [version]$neo -lt $required) {
            $issues.Add("NeoForge $neo 不满足同分支稳定版且不低于 $minimum 的要求。")
        }
    }

    # A never-started server may lack latest.log. Only the transport's explicit file-not-found
    # result is optional. Permission, connection and other failures must propagate.
    $log = $null
    try {
        $null = Receive-SftpFile -AliasName $AliasName -RemotePath '/logs/latest.log' -LocalPath $logPath
    } catch [IO.FileNotFoundException] {
        $logPath = $null
        $notes.Add('未找到 latest.log，无法核对历史运行状态。')
    }
    if ($logPath) {
        $log = Get-ModLogAnalysis -Path $logPath
        if ($log.VersionConflict) { $issues.Add('运行日志内的版本证据不一致或无效。') }
        if ($log.MinecraftVersion -and $log.MinecraftVersion -cne $mc) {
            $issues.Add("日志中的 Minecraft $($log.MinecraftVersion) 与启动参数不一致。")
        }
        if ($log.NeoForgeVersion -and $log.NeoForgeVersion -cne $neo) {
            $issues.Add("日志中的 NeoForge $($log.NeoForgeVersion) 与启动参数不一致。")
        }
        if ($log.JavaVersion -and [int]$log.JavaVersion.Split('.')[0] -lt 21) {
            $issues.Add("日志中的 Java $($log.JavaVersion) 低于 21。")
        }
        $notes.AddRange($log.Diagnostics)
    }
    if (!$log -or !$log.JavaVersion) { $notes.Add('未能从日志确认 Java 版本。') }
    [pscustomobject]@{
        MinecraftVersion = $mc
        NeoForgeVersion = $neo
        JavaVersion = if ($log) { $log.JavaVersion }
        LastState = if ($log) { $log.LastState } else { 'Unknown' }
        Compatible = ($issues.Count -eq 0)
        Issues = $issues.ToArray()
        Diagnostics = $notes.ToArray()
        ArgumentsPath = $argumentsPath
        LogPath = $logPath
        OfflineMode = if ($log) { $log.OfflineMode }
        Whitelist = if ($log) { $log.Whitelist }
        Blacklist = if ($log) { $log.Blacklist }
        ErrorCount = if ($log) { $log.ErrorCount }
        WarningCount = if ($log) { $log.WarningCount }
    }
}
