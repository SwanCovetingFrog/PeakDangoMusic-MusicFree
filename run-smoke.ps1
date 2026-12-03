param(
  [Parameter(Mandatory = $true)][string]$PluginPath,
  [string]$Query = 'hello'
)
$jdk = 'D:\Programs\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$mu = 'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\artifacts\muonium'
$test = 'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\artifacts\muonium-deps\smoke'
New-Item -ItemType Directory -Force -Path $test | Out-Null
& "$jdk\bin\javac.exe" -encoding UTF-8 --release 21 -cp "$mu\*" -d $test `
  'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\source\MuoniumBridge\test\MusicFreeSmoke.java'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$jdk\bin\java.exe" "-Dpeak.mf.debug=1" -cp "$mu\*;$test" MusicFreeSmoke $PluginPath $Query
exit $LASTEXITCODE
