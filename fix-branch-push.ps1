$ErrorActionPreference = 'Stop'
$root = 'D:\001XiaomiMiMoProjects\PeakDangoMusic-247'
Set-Location $root

# 忽略备份目录
$gi = Get-Content .gitignore -Raw
if ($gi -notmatch 'git-sha1-backup') {
  Add-Content .gitignore "`n.git-sha1-backup/"
  Add-Content .gitignore 'push*.log'
  Add-Content .gitignore 'push*.ps1'
  Add-Content .gitignore 'gh-api.ps1'
  Add-Content .gitignore 'check-no-plugin.ps1'
  Add-Content .gitignore 'reinit-*.ps1'
  Add-Content .gitignore 'find-jdk.ps1'
  Add-Content .gitignore 'size-report.ps1'
}
git rm -r --cached .git-sha1-backup --quiet 2>$null
git add -A
$env:GIT_AUTHOR_NAME = 'PeakDangoMusic'
$env:GIT_AUTHOR_EMAIL = 'peakdangomusic@users.noreply.github.com'
$env:GIT_COMMITTER_NAME = 'PeakDangoMusic'
$env:GIT_COMMITTER_EMAIL = 'peakdangomusic@users.noreply.github.com'
git commit --amend -m 'Initial import: PeakDangoMusic slim + MusicFree Node plugin host' --quiet

# master -> main
git branch -M main

$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'never'
git push -u origin main --force 2>&1 | Out-String | Write-Output
Write-Output ('push_exit=' + $LASTEXITCODE)
Write-Output ('branch=' + (git rev-parse --abbrev-ref HEAD))
Write-Output ('format=' + (git rev-parse --show-object-format))
