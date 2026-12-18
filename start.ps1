# Starts the backend (http://localhost:8080) and the frontend (http://localhost:5173) in their own windows,
# then opens the app in your browser. Close the two windows to stop.
$root = $PSScriptRoot

Start-Process powershell -ArgumentList '-NoExit', '-Command', "Set-Location '$root\backend'; .\gradlew.bat bootRun"

if (!(Test-Path "$root\frontend\node_modules")) {
    Push-Location "$root\frontend"
    npm install
    Pop-Location
}
Start-Process powershell -ArgumentList '-NoExit', '-Command', "Set-Location '$root\frontend'; npm run dev"

Start-Sleep -Seconds 10
Start-Process "http://localhost:5173"
