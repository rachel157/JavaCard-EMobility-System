$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $RepoRoot

$AppletClassesDir = Join-Path $RepoRoot "build\applet-classes"
if (-not (Test-Path $AppletClassesDir)) {
    Write-Host "[1/3] Bien dich JavaCard Applet (build/applet-classes) voi JDK 8..." -ForegroundColor Cyan
    & ant compile-applet
    if ($LASTEXITCODE -ne 0) {
        throw "Khong the bien dich JavaCard Applet. Vui long kiem tra JDK 8 / Ant."
    }
}

$Jdk17Home = "C:\Program Files\Java\jdk-17"
if (Test-Path $Jdk17Home) {
    $env:JAVA_HOME = $Jdk17Home
    $env:Path = "$Jdk17Home\bin;$env:Path"
}

$JavaExe = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    "$env:JAVA_HOME\bin\java.exe"
} else {
    "java"
}

Write-Host "[2/3] Bien dich Spring Boot Backend & tao classpath..." -ForegroundColor Cyan
$BackendDir = Join-Path $RepoRoot "backend"
& mvn -f (Join-Path $BackendDir "pom.xml") compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt" -q
if ($LASTEXITCODE -ne 0) {
    throw "Bien dich Spring Boot Backend that bai."
}

Write-Host "[3/3] Khoi dong Backend (:8090) va mo Cloudflare Tunnel..." -ForegroundColor Cyan

if (-not $env:SPRING_PROFILES_ACTIVE) { $env:SPRING_PROFILES_ACTIVE = "dev" }
if (-not $env:KIOSK_API_KEY) { $env:KIOSK_API_KEY = "xanh-sm-dev-kiosk-key-2026" }

function ConvertTo-PsLiteral([string]$Value) {
    return "'" + ($Value -replace "'", "''") + "'"
}

$BackendCmd = @"
`$Host.UI.RawUI.WindowTitle = 'Xanh-SM Backend (:8090)'
Set-Location '$BackendDir'
`$env:JAVA_HOME = $(ConvertTo-PsLiteral $env:JAVA_HOME)
`$env:SPRING_PROFILES_ACTIVE = $(ConvertTo-PsLiteral $env:SPRING_PROFILES_ACTIVE)
`$env:KIOSK_API_KEY = $(ConvertTo-PsLiteral $env:KIOSK_API_KEY)
`$cp = (Get-Content -Raw -Path 'target\cp.txt').Trim()
`$fullCp = "target\classes;..\build\applet-classes;`$cp;libs\jcardsim-3.0.4.jar"
& '$JavaExe' -cp `$fullCp com.xanhsm.XanhSmApplication
"@

$Cloudflared = Get-Command cloudflared -ErrorAction SilentlyContinue
$TunnelExe = if ($Cloudflared) { "cloudflared" } else { "npx --yes cloudflared" }
$TunnelCmd = @"
`$Host.UI.RawUI.WindowTitle = 'Xanh-SM Tunnel (-> localhost:8090)'
Write-Host 'Dang mo duong ham HTTPS den http://localhost:8090 ...' -ForegroundColor Cyan
Write-Host 'Copy link https://xxxx.trycloudflare.com ben duoi de dan vao bien BACKEND_URL tren Vercel!' -ForegroundColor Yellow
$TunnelExe tunnel --url http://localhost:8090
"@

Start-Process powershell -ArgumentList @("-NoExit", "-Command", $BackendCmd)
Start-Process powershell -ArgumentList @("-NoExit", "-Command", $TunnelCmd)

Write-Host ""
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  Backend (:8090) va Cloudflare Tunnel dang khoi dong!" -ForegroundColor Green
Write-Host "  1. Copy link https://xxxx.trycloudflare.com tu cua so Tunnel" -ForegroundColor White
Write-Host "  2. Gan vao bien moi truong BACKEND_URL tren Vercel" -ForegroundColor White
Write-Host "  3. Redeploy Frontend tren Vercel (hoac chay npx vercel --prod)" -ForegroundColor White
Write-Host "============================================================" -ForegroundColor Cyan
