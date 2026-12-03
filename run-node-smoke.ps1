param(
  [Parameter(Mandatory = $true)][string]$PluginPath,
  [string]$Query = 'hello'
)
$ErrorActionPreference = 'Continue'
$jdk = 'D:\Programs\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$mu = 'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\artifacts\muonium'
$test = 'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\artifacts\muonium-deps\nodesmoke'
New-Item -ItemType Directory -Force -Path $test | Out-Null
Write-Host 'compiling...'
& "$jdk\bin\javac.exe" -encoding UTF-8 --release 21 -cp "$mu\*" -d $test "C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\source\MuoniumBridge\test\MusicFreeNodeSmoke.java"
Write-Host "javac exit=$LASTEXITCODE"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host 'running...'
Push-Location $mu
& "$jdk\bin\java.exe" -cp "$mu\*;$test" MusicFreeNodeSmoke $PluginPath $Query
$code = $LASTEXITCODE
Pop-Location
Write-Host "java exit=$code"
exit $code
