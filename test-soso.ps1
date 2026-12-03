$u = 'https://c.y.qq.com/soso/fcgi-bin/client_search_cp?format=json&p=1&n=5&w=hello'
$r = Invoke-WebRequest -Uri $u -Headers @{ Referer = 'https://y.qq.com'; 'User-Agent' = 'Mozilla/5.0' } -TimeoutSec 20
$t = [string]$r.Content
Write-Output ('len=' + $t.Length)
Write-Output $t.Substring(0, [Math]::Min(800, $t.Length))
