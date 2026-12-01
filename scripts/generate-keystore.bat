@echo off
rem Creates the Dinduy Frame signing keystore and prints the GitHub secrets to add.
rem Usage: scripts\generate-keystore.bat [output.jks]
setlocal
set OUT=%~1
if "%OUT%"=="" set OUT=dinduyframe.jks
if "%KS_ALIAS%"=="" set KS_ALIAS=dinduyframe
if exist "%OUT%" (echo Refusing to overwrite existing %OUT% & exit /b 1)
set /p PASS=Choose a keystore password (min 6 chars): 
keytool -genkeypair -keystore "%OUT%" -storetype PKCS12 -alias %KS_ALIAS% -keyalg RSA -keysize 4096 -validity 10000 -storepass "%PASS%" -keypass "%PASS%" -dname "CN=Dinduy Frame, OU=Dinduy, O=Dinduy, C=ID"
echo.
echo Add these four secrets in GitHub: Settings ^> Secrets and variables ^> Actions
echo   KS_ALIAS = %KS_ALIAS%
echo   KS_PASS  = (the password you typed)
echo   KEY_PASS = (the same password)
echo   KEYSTORE_B64 = the text printed below
powershell -NoProfile -Command "[Convert]::ToBase64String([IO.File]::ReadAllBytes('%OUT%'))"
endlocal
