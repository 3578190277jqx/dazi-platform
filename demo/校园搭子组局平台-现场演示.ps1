[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$ProjectRoot,
    [switch]$Auto
)
$ErrorActionPreference = 'Stop'
$project = (Resolve-Path -LiteralPath $ProjectRoot).Path
$jar = Join-Path $project 'target\dazi-platform.jar'
$java = Join-Path $project 'env\jdk\bin\java.exe'
$redis = Join-Path $project 'env\redis\redis-server.exe'
$redisConfig = Join-Path $project 'env\redis\redis-dazi.conf'
$mongo = Join-Path $project 'env\mongodb\bin\mongod.exe'
foreach ($file in @($jar,$java,$redis,$redisConfig,$mongo)) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "找不到 $file。请确认选中新版项目目录。如无 Jar，请先运行「编译打包.bat」。"
    }
}

function Get-LocalPort {
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    try {
        $listener.Start()
        return $listener.LocalEndpoint.Port
    } finally { $listener.Stop() }
}

function Start-DemoProcess([string]$Name, [string]$Program, [string[]]$Arguments) {
    $params = @{
        FilePath = $Program
        ArgumentList = $Arguments
        WindowStyle = 'Hidden'
        PassThru = $true
        WorkingDirectory = $run
        RedirectStandardOutput = (Join-Path $run "$Name.log")
        RedirectStandardError = (Join-Path $run "$Name.err.log")
    }
    $processes.Add((Start-Process @params))
}

function Wait-LocalPort([int]$Port, $Process) {
    for ($i=0; $i -lt 50; $i++) {
        if ($Process.HasExited) { break }
        $client = [Net.Sockets.TcpClient]::new()
        try {
            $client.Connect('127.0.0.1', $Port)
            return
        } catch {
            Start-Sleep -Milliseconds 200
        } finally { $client.Dispose() }
    }
    throw "端口 $Port 未就绪。"
}

function Request-Dazi([string]$Route, [string]$Method='GET', [int]$Expected=0) {
    $result = Invoke-RestMethod -Uri "$base$Route" -Method $Method -TimeoutSec 4
    if ($result.code -ne $Expected) {
        throw "$Method $Route 响应 $($result | ConvertTo-Json -Compress -Depth 8)，预期业务码 $Expected。"
    }
    return $result
}

function Show-Json([string]$Label, $Object) {
    Write-Host $Label -ForegroundColor Cyan
    Write-Host (ConvertTo-Json -InputObject $Object -Depth 8 -Compress)
}

function Step([string]$Title) {
    if (-not $Auto) { [void](Read-Host '按 Enter 继续') }
    Write-Host ""
    Write-Host $Title -ForegroundColor Yellow
}

$ports = @()
while ($ports.Count -lt 3) {
    $port = Get-LocalPort
    if ($port -notin $ports) { $ports += $port }
}
$redisPort,$mongoPort,$appPort=$ports
$run = Join-Path ([IO.Path]::GetTempPath()) ('dazi-defense-' + [Guid]::NewGuid().ToString('N'))
$mongoData = Join-Path $run 'mongo'
New-Item -ItemType Directory -Path $mongoData -Force | Out-Null
$processes = [Collections.Generic.List[Diagnostics.Process]]::new()
$base = "http://127.0.0.1:$appPort"

try {
    Write-Host "正在启动独立演示实例 $base"
    Start-DemoProcess 'redis' $redis @(('"{0}"' -f $redisConfig),'--port',$redisPort,'--dir',('"{0}"' -f $run))
    Start-DemoProcess 'mongo' $mongo @('--dbpath',('"{0}"' -f $mongoData),'--port',$mongoPort,'--bind_ip','127.0.0.1')
    Wait-LocalPort $redisPort $processes[0]
    Wait-LocalPort $mongoPort $processes[1]
    Start-DemoProcess 'app' $java @('-Dfile.encoding=UTF-8','-jar',('"{0}"' -f $jar),'--server.address=127.0.0.1',
        "--server.port=$appPort","--spring.redis.port=$redisPort","--spring.data.mongodb.port=$mongoPort",
        '--spring.redis.host=127.0.0.1','--spring.data.mongodb.host=127.0.0.1','--spring.data.mongodb.database=dazi_platform')
    Wait-LocalPort $appPort $processes[2]
    $health = $null
    for ($i=0; $i -lt 45; $i++) {
        if ($processes[2].HasExited) { break }
        try {
            $candidate = Request-Dazi '/m0/health'
            if ($candidate.data.redis -eq 'PONG' -and $candidate.data.users -eq 6 -and $candidate.data.activities -eq 3) {
                $health = $candidate
                break
            }
        } catch { Write-Verbose $_ }
        Start-Sleep -Milliseconds 250
    }
    if ($null -eq $health) { throw '自检未达到 Redis PONG、6 名用户、3 场活动。' }
    Show-Json '[0/4] M0 环境自检' $health.data

    Step '[1/4] M2 连续查询同一用户的学习搭子'
    $cold = (Request-Dazi '/m2/match?userId=u1').data
    $warm = (Request-Dazi '/m2/match?userId=u1').data
    if ($cold.cached -ne $false -or $warm.cached -ne $true -or @($cold.list).Count -ne 2 -or @($warm.list).Count -ne 2) {
        throw '匹配缓存结果与预期不符。'
    }
    Show-Json '第一次' $cold
    Show-Json '第二次' @{cached=$warm.cached; remainTtl=$warm.remainTtl; candidateCount=@($warm.list).Count}

    Step '[2/4] M3 满员时入队，取消后从队首补位'
    $before = (Request-Dazi '/m3/a1').data
    Show-Json '活动开始状态' @{activityId='a1'; enrolled=$before.enrolled; capacity=$before.capacity; waitlist=@($before.waitlist)}
    $one = (Request-Dazi '/m3/a1/signup?userId=u6' POST).data
    $two = (Request-Dazi '/m3/a1/signup?userId=u5' POST).data
    $queued = (Request-Dazi '/m3/a1').data
    Show-Json 'u6 与 u5 先后排队' @{first=$one; second=$two; waitlist=@($queued.waitlist)}
    $cancel = (Request-Dazi '/m3/a1/cancel?userId=u1' POST).data
    $after = (Request-Dazi '/m3/a1').data
    if ($before.enrolled -ne 4 -or $before.capacity -ne 4 -or
        $one.status -ne 'WAITLIST' -or $one.position -ne 1 -or $two.status -ne 'WAITLIST' -or $two.position -ne 2 -or
        ($queued.waitlist -join ',') -ne 'u6,u5' -or $cancel.promoted -ne 'u6' -or
        ($after.waitlist -join ',') -ne 'u5' -or $after.enrolled -ne 4) { throw '候补结果与预期不符。' }
    Show-Json 'u1 取消后，u6 递补' @{promoted=$cancel.promoted; enrolled=$after.enrolled; capacity=$after.capacity; waitlist=@($after.waitlist)}

    Step '[3/4] M4 点赞去重与日榜'
    $like = Request-Dazi '/m4/like?activityId=a2&userId=u4' POST
    $duplicate = Request-Dazi '/m4/like?activityId=a2&userId=u4' POST 409
    $liked = (Request-Dazi '/m4/like/status?activityId=a2&userId=u4').data
    $rank = (Request-Dazi '/m4/rank?period=day&topN=3').data
    if ($like.data.likeCount -ne 4 -or -not $liked.liked -or [int]$liked.likeCount -ne 4 -or $rank.list[0].activityId -ne 'a2') {
        throw '点赞计数或日榜与预期不符。'
    }
    Show-Json '首次点赞、重复点赞与当前计数' @{first=$like.data; repeatCode=$duplicate.code; likeCount=$liked.likeCount}
    Show-Json '日榜 Top 3' $rank

    Step '[4/4] M6 短时防重复提交'
    $submit = Request-Dazi '/m6/activities/a1/submit?userId=u5' POST
    $repeat = Request-Dazi '/m6/activities/a1/submit?userId=u5' POST 429
    Show-Json '10 秒内连续提交的 JSON 业务码' @{firstCode=$submit.code; secondCode=$repeat.code}
    Write-Host '四段演示均通过。' -ForegroundColor Green
    if (-not $Auto) { [void](Read-Host '按 Enter 停止本次演示实例') }
} finally {
    for ($i=$processes.Count-1; $i -ge 0; $i--) {
        if (-not $processes[$i].HasExited) {
            Stop-Process -Id $processes[$i].Id -ErrorAction SilentlyContinue
            [void]$processes[$i].WaitForExit(3000)
        }
    }
    Write-Host "本次临时数据与日志目录 $run"
}
