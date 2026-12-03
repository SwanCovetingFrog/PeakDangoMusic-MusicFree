Set-Location 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247'
$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'never'
Write-Output '=== HTTP/1.1 push ==='
git -c http.version=HTTP/1.1 -c protocol.version=1 push -u origin main 2>&1 | Out-String | Write-Output
Write-Output ('exit=' + $LASTEXITCODE)
