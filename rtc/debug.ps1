# Snapshot: pwsh -File rtc/debug.ps1 -Serial DEVICE
# Live capture: pwsh -File rtc/debug.ps1 -Serial DEVICE -Follow
param([string]$Serial,[switch]$Follow,[string]$Adb="C:\Android\sdk\platform-tools\adb.exe")
$ErrorActionPreference="Stop"
[Console]::OutputEncoding=[Text.Encoding]::UTF8
if(!(Test-Path -LiteralPath $Adb)){$Adb=(Get-Command adb -ErrorAction Stop).Source}
if(!$Serial){
    $matchesDevice=@(& $Adb devices | ForEach-Object {
        if($_ -match '^(\S+)\s+device$'){
            $device=$Matches[1]
            if((& $Adb -s $device shell pm path ru.maxold.app) -match '^package:'){$device}
        }
    })
    if($matchesDevice.Count -ne 1){throw "Specify one OldMax device with -Serial"}
    $Serial=$matchesDevice[0]
}
$folder=Join-Path (Split-Path $PSScriptRoot) 'build/diagnostics'
New-Item -ItemType Directory -Force $folder | Out-Null
$path=Join-Path $folder ("OldMax-"+(Get-Date -Format yyyyMMdd-HHmmss-fff)+".log")
$filter=@('-s',$Serial,'logcat','-v','threadtime')
if(!$Follow){$filter+='-d'}
$filter+=@('OldMax:V','OldMaxTrace:V','OldMaxRTC:V','OldMaxVideo:V','AndroidRuntime:E','*:S')
$writer=[IO.StreamWriter]::new($path,$false,[Text.UTF8Encoding]::new($false))
$writer.AutoFlush=$true
Write-Output $path
try {
    $writer.WriteLine("OldMax diagnostic log "+(Get-Date -Format o))
    foreach($prop in 'ro.product.model','ro.build.version.sdk','ro.product.cpu.abi'){
        $writer.WriteLine($prop+' '+(& $Adb -s $Serial shell getprop $prop))
    }
    $crashPid=''
    & $Adb @filter | ForEach-Object {
        if($_ -match '^(\S+\s+\S+)\s+(\d+)\s+\d+\s+([VDIWEF])\s+(\S+?)\s*:\s*(.*)$'){
            $time=$Matches[1];$proc=$Matches[2];$level=$Matches[3];$tag=$Matches[4];$line=$Matches[5]
            if($tag -eq 'AndroidRuntime'){
                if($line -match '^Process: ru\.maxold\.app,'){$crashPid=$proc}
                if($proc -ne $crashPid -or $line -notmatch '^(at ru\.maxold\.|at org\.webrtc\.|(?:Caused by: )?[\w.]+(?:Exception|Error)\b|Process: ru\.maxold\.)'){return}
                $line=$line -replace '((?:Exception|Error)):.*','$1'
            }
            if($line -match '(?i)(print:|token|password|authorization|cookie|secret|vcp|ice-pwd|ice-ufrag|joincall|candidate:|fingerprint:|endpoint|[{}])'){return}
            $line=$line -replace '(?:https?|wss?|content|file)://\S+','[url]' -replace '\b(?:\d+\.){3}\d+\b','[ip]' -replace '\+?\d[\d ()-]{6,}\d','[number]' -replace '[a-zA-Z0-9_+=/-]{36,}','[redacted]'
            $writer.WriteLine("$time $proc $level $tag $line")
            if($writer.BaseStream.Position -gt 8388608){throw "8 MiB limit reached"}
        }
    }
    if($LASTEXITCODE){throw "ADB failed"}
} finally {$writer.Dispose()}
