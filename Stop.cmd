@echo off
setlocal
chcp 65001 >nul
pushd "%~dp0" || exit /b 1
if not exist .env goto missing
docker compose --env-file .env -f compose.yaml stop -t 60
if not errorlevel 1 echo 服务已停止，数据卷已保留。再次启动请双击 Start.cmd。
goto finish
:missing
echo 找不到当前演示的 .env 文件。
:finish
pause
popd
