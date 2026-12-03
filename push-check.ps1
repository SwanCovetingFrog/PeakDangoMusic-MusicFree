Set-Location 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247'
try {
  $r = Invoke-WebRequest -Uri 'https://github.com/SwanCovetingFrog/PeakDangoMusic-MusicFree.git/info/refs?service=git-upload-pack' -TimeoutSec 30 -UseBasicParsing
  Write-Output ('status=' + $r.StatusCode)
  Write-Output ('len=' + $r.RawContentLength)
} catch {
  Write-Output ('HTTP_ERR: ' + $_.Exception.Message)
}
Write-Output '--- ls-remote ---'
$env:GIT_TERMINAL_PROMPT = '0'
git ls-remote origin HEAD 2>&1 | Out-String | Write-Output
Write-Output ('exit=' + $LASTEXITCODE)
