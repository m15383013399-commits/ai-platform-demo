@echo off
setlocal
set "JAVA_HOME=C:\Users\wangx\.jdks\ms-17.0.21.0.2"
set "PATH=%JAVA_HOME%\bin;%PATH%"
cd /d "%~dp0backend"
if not exist "target\ai-platform-backend-0.1.0.jar" (
  call mvn -q -DskipTests package
)
java -jar target\ai-platform-backend-0.1.0.jar
pause
