@echo off
setlocal
chcp 65001 >nul
pushd "%~dp0" || exit /b 1
if not exist .env goto missing
docker compose --env-file .env -f compose.yaml ps -a
docker compose --env-file .env -f compose.yaml logs --tail 15 api web db graph cache
goto finish
:missing
echo 未找到本地配置。请先运行 Start.cmd。
:finish
pause
popd
