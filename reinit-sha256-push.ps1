$ErrorActionPreference = 'Stop'
$root = 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247'
Set-Location $root

# 备份旧 .git
if (Test-Path "$root\.git-sha1-backup") { Remove-Item "$root\.git-sha1-backup" -Recurse -Force }
if (Test-Path "$root\.git") { Move-Item "$root\.git" "$root\.git-sha1-backup" }

# 用 SHA-256 重建
git init --object-format=sha256
Write-Output ('format=' + (git rev-parse --show-object-format))

git add -A
$env:GIT_AUTHOR_NAME = 'PeakDangoMusic'
$env:GIT_AUTHOR_EMAIL = 'peakdangomusic@users.noreply.github.com'
$env:GIT_COMMITTER_NAME = 'PeakDangoMusic'
$env:GIT_COMMITTER_EMAIL = 'peakdangomusic@users.noreply.github.com'
git commit -m 'Initial import: PeakDangoMusic slim + MusicFree Node plugin host'

git remote add origin https://github.com/SwanCovetingFrog/PeakDangoMusic-MusicFree.git
$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'never'
git push -u origin main 2>&1 | Out-String | Write-Output
Write-Output ('push_exit=' + $LASTEXITCODE)
git log -1 --format='%h %s'
