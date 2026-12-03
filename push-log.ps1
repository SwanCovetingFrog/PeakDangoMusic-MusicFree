Set-Location 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247'
$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'never'
git push -u origin main 2>&1 | Out-File -FilePath 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247\push.log' -Encoding utf8
Write-Output ('exit=' + $LASTEXITCODE)
Get-Content 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247\push.log'
