Set-Location 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247'
$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'never'
$env:GIT_TRACE = '1'
$env:GIT_CURL_VERBOSE = '1'
git push -u origin main 2>&1 | Out-File 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247\push-trace.log' -Encoding utf8
Write-Output ('exit=' + $LASTEXITCODE)
# 只看关键行
Select-String -Path 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247\push-trace.log' -Pattern 'hash|sha256|sha1|capability|receive-pack|fatal|error|HTTP/' | ForEach-Object { $_.Line } | Select-Object -First 40
