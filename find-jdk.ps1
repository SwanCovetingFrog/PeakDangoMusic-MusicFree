$ErrorActionPreference = SilentlyContinue
Write-Output ("JAVA_HOME_Machine=" + [Environment]::GetEnvironmentVariable("JAVA_HOME","Machine"))
Write-Output ("JAVA_HOME_User=" + [Environment]::GetEnvironmentVariable("JAVA_HOME","User"))
$roots = @(
  "C:\Program Files\Java",
  "C:\Program Files\Eclipse Adoptium",
  "C:\Program Files\Microsoft",
  "C:\Program Files\Amazon Corretto",
  "C:\Program Files\Zulu",
  "C:\Program Files\BellSoft",
  "C:\Users\38496\.jdks",
  "C:\Users\38496\scoop\apps",
  "C:\ProgramData\chocolatey\lib"
)
foreach ($root in $roots) {
  if (Test-Path $root) {
    Get-ChildItem $root -Directory | ForEach-Object {
      $javac = Join-Path $_.FullName "bin\javac.exe"
      if (Test-Path $javac) { Write-Output $javac }
      # also one level deeper e.g. jdk-21.0.x+jdk
      Get-ChildItem $_.FullName -Directory -ErrorAction SilentlyContinue | ForEach-Object {
        $j2 = Join-Path $_.FullName "bin\javac.exe"
        if (Test-Path $j2) { Write-Output $j2 }
      }
    }
  }
}
$cmd = Get-Command javac -ErrorAction SilentlyContinue
if ($cmd) { Write-Output ("PATH_JAVAC=" + $cmd.Source) }
