# Run from PowerShell 7 with a JDK 21 on PATH. No game process or user saves are involved.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $artDir = New-Item -ItemType Directory -Force build/art-criteria
    javac -d $artDir tools/GenerateMobArt.java
    if ($LASTEXITCODE -ne 0) { throw "javac" }
    foreach ($case in 'solid','subtle','single','boundary','corner','strip','edge','island','diagonal'){
       $src=New-Item -ItemType Directory -Force (Join-Path $artDir $case)
       $color=switch ($case){'solid' {'110000'} 'subtle' {'1C0000'} default {'1D0000'}}
       $tile=if($case -eq 'single') {'a'} else { @('aaaa','aaba','aaaa') }
       # A bright seam elsewhere must not hide a flat or nearly flat patch.
       if ($case -eq 'corner') { $tile = @('ccccc','caaaa','caada','caaaa') }
       if ($case -eq 'strip') { $tile = @('caa','caa','caa','caa','caa','caa') }
       if ($case -eq 'edge') { $tile = @('caaaaaa','caaaaaa','ccccccc') }
       if ($case -in 'island','diagonal') {
           $tile = @('aabaaaaa','aaaabbaa','bbaaaaba','aaabaaaa','abaaaabb','aaaaabaa')
           if ($case -eq 'diagonal') { $tile = @('aabbaa','aabbaa','bbaabb','bbaabb') * 3 }
           $color = 'FF5500'
       }
       Set-Content (Join-Path $src 'sample.pixels') -Encoding ascii -Value (@('a 110000',"b $color",'c FF0000','d 190000','[probe]')+$tile)
       $result = java '-Djava.awt.headless=true' -cp $artDir GenerateMobArt $src (Join-Path $artDir 'probe-output') 2>&1
       $status=$LASTEXITCODE
       $reason = switch ($case){ 'solid' {'solid colour'} 'subtle' {'low contrast'} 'single' {'TAS_MOB_ART'} 'boundary' {'TAS_MOB_ART_REVIEW'} 'island' {'connected solid area=35'} 'diagonal' {'TAS_MOB_ART'} default {'low contrast patch'} }
       if(($case -notin 'single','boundary','island','diagonal') -ne ($status -ne 0) -or !($result -match $reason)) { throw "bad result $case $result" }
       if ($case -eq 'diagonal' -and ($result -match 'connected solid area')) {throw "diagonal join"}
       Write-Output "TAS_ART_CRITERION $case PASS status=$status expected=$reason"
    }
    java '-Djava.awt.headless=true' -cp $artDir GenerateMobArt art/mobs (Join-Path $artDir 'normal')
    if ($LASTEXITCODE -ne 0) { throw "normal data failed" }
} finally {
    Pop-Location
}
