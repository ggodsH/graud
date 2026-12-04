@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo ============================================
echo   正在构建守卫模组（首次需下载依赖，请耐心等待）
echo ============================================
call gradlew.bat build --no-daemon
if %ERRORLEVEL% NEQ 0 (
  echo.
  echo 构建失败，请把上面的红色报错内容发给我，我来修。
  echo.
  pause
  exit /b 1
)
echo.
echo 构建成功！
echo 成品位置：build\libs\guardmod-1.0.0.jar
echo 把它放进 .minecraft\mods 就能用了。
echo.
pause
