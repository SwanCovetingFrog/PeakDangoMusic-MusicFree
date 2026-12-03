$root = 'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\artifacts'
Write-Host '=== ZIPs ==='
Get-ChildItem $root -File -Filter '*.zip' | ForEach-Object {
  '{0}  {1:N1} MB' -f $_.Name, ($_.Length / 1MB)
}
Write-Host ''
Write-Host '=== muonium top ==='
Get-ChildItem (Join-Path $root 'muonium') -Recurse -File -ErrorAction SilentlyContinue |
  Sort-Object Length -Descending | Select-Object -First 20 |
  ForEach-Object {
    $rel = $_.FullName.Substring((Join-Path $root 'muonium').Length + 1)
    '{0,8:N2} MB  {1}' -f ($_.Length / 1MB), $rel
  }
Write-Host ''
Write-Host '=== folia top ==='
$folia = Join-Path $root 'folia'
if (Test-Path $folia) {
  Get-ChildItem $folia -Recurse -File |
    Sort-Object Length -Descending | Select-Object -First 15 |
    ForEach-Object {
      $rel = $_.FullName.Substring($folia.Length + 1)
      '{0,8:N2} MB  {1}' -f ($_.Length / 1MB), $rel
    }
} else { Write-Host '(missing)' }
Write-Host ''
Write-Host '=== dll ==='
Get-ChildItem (Join-Path $root '..') -Recurse -Filter 'PeakDangoMusic.dll' -ErrorAction SilentlyContinue |
  Select-Object -First 5 FullName, Length |
  ForEach-Object { '{0}  {1:N1} KB' -f $_.FullName, ($_.Length / 1KB) }
Get-ChildItem 'C:\Users\38496\XiaomiMiMoProjects\PeakDangoMusic-247\source\PeakDangoMusic\bin\Release' -Recurse -Filter '*.dll' -ErrorAction SilentlyContinue |
  ForEach-Object { '{0}  {1:N1} KB' -f $_.FullName, ($_.Length / 1KB) }
