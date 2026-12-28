@echo off
rem run.bat test   |   run.bat <data-folder> [--serve 8080]
setlocal
set "data=%~f1"
set "mode=%~1"
cd /d "%~dp0"
if "%mode%"=="" (echo usage: run.bat ^<data-folder^> & exit /b 2)
if not exist lib mkdir lib
if not exist build mkdir build
set base=https://repo1.maven.org/maven2
if not exist lib\sqlite-jdbc.jar curl -fsSL %base%/org/xerial/sqlite-jdbc/3.46.1.3/sqlite-jdbc-3.46.1.3.jar -o lib\sqlite-jdbc.jar || exit /b 1
if not exist lib\slf4j-api.jar curl -fsSL %base%/org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar -o lib\slf4j-api.jar || exit /b 1
set "cp=build;lib\sqlite-jdbc.jar;lib\slf4j-api.jar"
javac -d build -cp "%cp%" src\*.java test\*.java || exit /b 1
if /i "%mode%"=="test" (java -cp "%cp%" SelfTest) else (java -Xmx2g -cp "%cp%" Main --data "%data%" %2 %3)
