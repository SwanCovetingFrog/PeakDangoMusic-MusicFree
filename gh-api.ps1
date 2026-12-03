try {
  $r = Invoke-RestMethod -Uri 'https://api.github.com/repos/SwanCovetingFrog/PeakDangoMusic-MusicFree' -TimeoutSec 30 -Headers @{ 'User-Agent' = 'PeakDangoMusic-push' }
  Write-Output ('full_name=' + $r.full_name)
  Write-Output ('empty=' + $r.empty)
  Write-Output ('default_branch=' + $r.default_branch)
  Write-Output ('size_kb=' + $r.size)
  Write-Output ('message=' + $r.message)
} catch {
  Write-Output ('ERR: ' + $_.Exception.Message)
  if ($_.Exception.Response) {
    $sr = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
    Write-Output $sr.ReadToEnd()
  }
}
