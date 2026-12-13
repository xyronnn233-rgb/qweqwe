@echo off
chcp 65001 >nul
call gradlew.bat build
echo.
echo Готовый мод: build\libs\chunkhelper-1.0.0.jar
pause
