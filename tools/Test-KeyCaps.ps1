#Requires -Version 7.0
# Standalone, read-only. Use -Pending before the language owner has merged build/play52.
param([switch] $Pending)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$resources=Join-Path $root 'src/main/resources'
$source=Join-Path $root 'src/main/java/dev/theancientsouls'
function Read-KeyDocument([string] $file) {
    return (Get-Content -Raw -Encoding utf8 -LiteralPath $file | ConvertFrom-Json -AsHashtable)
}
$problems=[System.Collections.Generic.List[string]]::new()
$assets=Join-Path $resources 'assets'
$font=Read-KeyDocument (Join-Path $assets 'minecraft/font/default.json')
$atlas=$font.providers | Where-Object file -CEQ 'the_ancient_souls:font/keycaps.png'
$points=($atlas.chars -join '').ToCharArray()
if ($points.Count -ne 104 -or $atlas.height -ne 9 -or $atlas.ascent -ne 8) { $problems.Add('Incorrect keycap atlas metrics') }
for($i=0;$i -lt $points.Count;$i++) {
    if ([int]$points[$i] -ne 0xef40+$i) { $problems.Add("Wrong character at $i") }
}
$bytes=[System.IO.File]::ReadAllBytes((Join-Path $assets 'the_ancient_souls/textures/font/keycaps.png'))
if([BitConverter]::ToString($bytes,16,8) -ne '00-00-00-F0-00-00-00-75') { $problems.Add('Expected 240x117 keycap PNG') }
$registrations=Read-KeyDocument (Join-Path $resources 'the_ancient_souls.gear.mixins.json')
foreach($class in 'KeyCapsMixin','KeyCapNarrationMixin') {
    if ($class -notin $registrations.client -or $class -in $registrations.mixins) { $problems.Add("$class must be client only") }
}
$tables=@{}
foreach($locale in 'zh_cn','en_us') {
    $table=Read-KeyDocument (Join-Path $assets "the_ancient_souls/lang/$locale.json")
    if ($Pending) {
        $patch=Read-KeyDocument (Join-Path $root "build/play52/keys_$locale.json")
        foreach($k in $patch.Keys) { $table[$k]=$patch[$k] }
    }
    $tables[$locale]=$table
}
$found=0
$tokenPattern='\{key:([a-z0-9_.-]+)\}'
$fixed='^(shift|ctrl|alt|esc|tab|enter|space|pgup|pgdn|home|end|del|ins|back|caps|cmd|win|lsh|rsh|lct|rct|lal|ral|num|up|dn|lt|rt|arrows|left|right|middle|wheel|wheel_up|wheel_down|drag|unbound|move|[a-z0-9]|f([1-9]|1[0-9]|2[0-5]))$'
$labels='(左击|右击|左键|右键|使用键|腰带键|方向键|翻页键|按 G|\[%(?:\d+\$)?s\]|\b(Shift|Ctrl|Esc|right[- ]clicks?|left[- ]clicks?|hold use|press G|page down|page up|right mouse|left mouse)\b)'
foreach($id in ($tables.zh_cn.Keys + $tables.en_us.Keys | Sort-Object -Unique)) {
    if ($id -match '^input\.the_ancient_souls\.') { continue } # Spoken names
    $hasTokens=$false
    foreach($locale in 'zh_cn','en_us') {
        $value=[string]$tables[$locale][$id]
        $raw=$value -creplace $tokenPattern,''
        if($raw -match '\{key:' -or $raw -cmatch $labels) { $problems.Add("$locale $id has a literal button or malformed token") }
        if($value -eq $raw) { continue }
        $hasTokens=$true
        if ($id -notmatch '\.the_ancient_souls\.|^the_ancient_souls\.configuration\.' -or $id.StartsWith('key.')) { $problems.Add("$id not in the mixin scope") }
        foreach ($m in [regex]::Matches($value,$tokenPattern)) {
            $button=$m.Groups[1].Value
            if ($button -cmatch $fixed -or $button -cmatch '^key\.(attack|sneak|use|jump|sprint|forward)$') { continue }
            if (!$button.StartsWith('key.the_ancient_souls.') -or !$tables[$locale].Contains($button)) { $problems.Add("$locale $id unknown input $button") }
        }
    }
    if ($hasTokens) {
        $found++
        foreach($pattern in $tokenPattern,'%(?:\d+\$)?s') {
            $first=([regex]::Matches($tables.zh_cn[$id],$pattern).Value | Sort-Object -Unique) -join ','
            $other=([regex]::Matches($tables.en_us[$id],$pattern).Value | Sort-Object -Unique) -join ','
            if ($first -cne $other) { $problems.Add("$id bilingual mismatch $first vs $other") }
        }
    }
}
if ($found -lt 70) { $problems.Add("Unexpectedly low token coverage $found") }
$java=Get-ChildItem -LiteralPath $source -Recurse -File -Filter '*.java' |
    Where-Object Name -NotIn 'KeyCaps.java','InventoryOptions.java' # Config-file comments have translated in-game tooltips.
foreach($hit in ($java | Select-String -CaseSensitive -Pattern 'getTranslatedKeyMessage\(|"(Shift|Ctrl|Esc|右击|左击|右键|左键|使用键|腰带键|滚轮)(?:\b|[+ ]).*"')) {
    $problems.Add("Review rendered input in $($hit.Filename):$($hit.LineNumber)")
}
if ($problems.Count) {throw ($problems -join [Environment]::NewLine)}
"OK. $found translation pairs with inline input tokens. 104 glyphs. $($java.Count) Java files checked. Client-only mixins registered."
