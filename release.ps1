# Сборка подписанного APK с R8 и публикация релиза на GitHub
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-Location $PSScriptRoot
$ver = '1.1'
$dir = "$env:USERPROFILE\.djdeck-signing"

if (-not (Test-Path "$dir\djdeck.jks")) {
    $kt = (Get-Command keytool -ErrorAction SilentlyContinue).Source
    if (-not $kt) {
        $kt = (Get-ChildItem "$env:JAVA_HOME\bin", "$env:USERPROFILE\.gradle\jdks", "C:\Program Files" -Recurse -Filter keytool.exe -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
    }
    if (-not $kt) { throw 'Не найден keytool.exe (входит в JDK)' }
    New-Item -ItemType Directory $dir -Force | Out-Null
    $pw = -join ((48..57) + (65..90) + (97..122) | Get-Random -Count 24 | ForEach-Object { [char]$_ })
    & $kt -genkeypair -keystore "$dir\djdeck.jks" -alias djdeck -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=DjDeck' -storepass $pw -keypass $pw
    "storeFile=djdeck.jks`npassword=$pw" | Set-Content "$dir\signing.properties"
    "Создан новый ключ в $dir. Сделайте его копию!"
}

.\gradlew.bat assembleRelease
$apk = 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $apk)) { throw 'Подписанный APK не получился' }
Copy-Item $apk "DjDeck-$ver.apk" -Force
$hash = (Get-FileHash "DjDeck-$ver.apk" -Algorithm SHA256).Hash

git add -A
if (git status --porcelain) { git commit -m "Релиз $ver (R8, подпись)" }
git push
gh release create "v$ver" "DjDeck-$ver.apk" --title "DjDeck $ver" --notes "Android 11+. SHA-256: $hash"
