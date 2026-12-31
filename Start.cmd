@echo off
setlocal EnableExtensions DisableDelayedExpansion
chcp 65001 >nul
pushd "%~dp0" || exit /b 1
title AI Platform - Windows x64
echo [1/4] 正在检查 Docker 和交付文件 ...
where docker >nul 2>&1 || goto nodocker
docker compose version >nul 2>&1 || goto nodocker
docker info --format "{{.OSType}}" 2>nul | findstr /i /x "linux" >nul || goto nodocker
if not exist app\platform.jar goto corrupt
if not exist compose.yaml goto corrupt
if not exist .env (
  powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $rng=[Security.Cryptography.RandomNumberGenerator]::Create(); function NewHex([int]$n){$bytes=New-Object byte[] $n;$rng.GetBytes($bytes);[BitConverter]::ToString($bytes).Replace('-','').ToLowerInvariant()}; $lines=@('COMPOSE_PROJECT_NAME=aidemo'+(NewHex 5)); $lines+=('DEMO_PORT=18573'); $lines+=('DEMO_LOGIN='+(NewHex 8)); foreach($key in 'DB','NEO','CACHE','SYNC','JWT'){$lines+=('DEMO_'+$key+'='+(NewHex 32))}; Set-Content -LiteralPath '.env.new' -Encoding ASCII -Value $lines; Move-Item -LiteralPath '.env.new' -Destination '.env'"
  if errorlevel 1 goto problem
)
for /f "tokens=1,2 delims==" %%A in (.env) do if "%%A"=="DEMO_PORT" set "DEMO_PORT=%%B"
if not defined DEMO_PORT goto problem
docker compose --env-file .env -f compose.yaml config -q || goto problem
echo [2/4] 正在准备 x64 镜像，首次运行可能需要几分钟 ...
if exist runtime\images.tar (
  docker image inspect demo-delivery/mysql:8.0 demo-delivery/neo4j:5.26-community demo-delivery/redis:7-alpine demo-delivery/nginx:alpine >nul 2>&1
  if errorlevel 1 docker load -i runtime\images.tar
  if errorlevel 1 goto problem
)
call :getimage mysql 8.0 7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b || goto problem
call :getimage neo4j 5.26-community 1d8d184679210c332c1ce719bc6b4d17dbed03ee80c419d0c10296fe6ecf3fd5 || goto problem
call :getimage redis 7-alpine 520775a41a63e77e06c73e35d2fd9cc15921a609516818796b4ecbb813078bc7 || goto problem
call :getimage nginx alpine 62ff2089abf5a9ed33bd232895bef5e22f7bb4b200675cec49a5ebc48e3d4ac8 || goto problem
echo [3/4] 正在启动服务。首次初始化可能需要几分钟 ...
docker compose --env-file .env -f compose.yaml up --pull never -d || goto problem
echo [4/4] 正在等待应用和三项数据库服务就绪 ...
powershell.exe -NoProfile -Command "$u='http://127.0.0.1:'+$env:DEMO_PORT+'/ai-platform/api/system/health'; $end=(Get-Date).AddMinutes(5);do {try{$h=(Invoke-RestMethod -Uri $u -TimeoutSec 6 -ErrorAction Stop).data; if($h.mysql -and $h.neo4j -and $h.redis){exit 0}}catch{};Start-Sleep -Seconds 3}while((Get-Date) -lt $end);exit 1"
if errorlevel 1 goto problem
echo.
echo 平台已就绪。可关闭此窗口，停止服务请双击 Stop.cmd。
echo 访问地址  http://127.0.0.1:%DEMO_PORT%/ai-platform/
echo 用户名    admin
for /f "tokens=1,2 delims==" %%A in (.env) do if "%%A"=="DEMO_LOGIN" echo 初始密码  %%B
echo 请勿转发运行生成的 .env 文件。如已改密请使用新密码。
start "" "http://127.0.0.1:%DEMO_PORT%/ai-platform/"
goto finish
:nodocker
echo 请安装并启动 Docker Desktop，切换到 Linux 容器模式，等引擎运行后重新双击 Start.cmd。
echo Windows 安装说明 https://docs.docker.com/desktop/setup/install/windows-install/
goto failed
:corrupt
echo 文件未解压完整或校验不通过。请将原始 ZIP 全部解压到新的短路径，如 D:\AI，再试。
goto failed
:problem
echo 启动未完成，请检查 Docker、端口和磁盘空间。可双击 Status.cmd 查看详情。
if exist .env docker compose --env-file .env -f compose.yaml ps -a
:failed
pause
popd
exit /b 1
:finish
pause
popd
exit /b 0


:getimage
docker image inspect demo-delivery/%1:%2 >nul 2>&1 && exit /b 0
docker pull --platform linux/amd64 %1@sha256:%3
if not errorlevel 1 (
  docker tag %1@sha256:%3 demo-delivery/%1:%2
  exit /b
)
docker pull --platform linux/amd64 mirror.gcr.io/library/%1@sha256:%3 || exit /b 1
docker tag mirror.gcr.io/library/%1@sha256:%3 demo-delivery/%1:%2
exit /b
