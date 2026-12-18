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
} else {
    Write-Host "[1/3] Da co build/applet-classes." -ForegroundColor Green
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
    throw "Bien dich Spring Boot Backend that bai. Vui long kiem tra JDK 17 & Maven."
}

$FrontendDir = Join-Path $RepoRoot "frontend"
if (-not (Test-Path (Join-Path $FrontendDir "node_modules"))) {
    Write-Host "[2.5/3] Cai dat dependencies cho Frontend..." -ForegroundColor Cyan
    & npm --prefix $FrontendDir install
    if ($LASTEXITCODE -ne 0) {
        throw "Khong the cai dat dependencies cho Frontend."
    }
}

Write-Host "[3/3] Khoi dong Backend (:8090) va Frontend (:3000)..." -ForegroundColor Cyan

$BackendCmd = @"
`$Host.UI.RawUI.WindowTitle = 'Xanh-SM Backend (:8090)'
Set-Location '$BackendDir'
`$env:JAVA_HOME = '$($env:JAVA_HOME)'
if (-not `$env:SPRING_PROFILES_ACTIVE) { `$env:SPRING_PROFILES_ACTIVE = 'dev' }
`$cp = (Get-Content -Raw -Path 'target\cp.txt').Trim()
`$fullCp = "target\classes;..\build\applet-classes;`$cp;D:\JavaCard\lib\jcardsim-3.0.4.jar"
& '$JavaExe' -cp `$fullCp com.xanhsm.XanhSmApplication
"@

$FrontendCmd = @"
`$Host.UI.RawUI.WindowTitle = 'Xanh-SM Frontend (:3000)'
Set-Location '$RepoRoot'
npm --prefix frontend run dev
"@

Start-Process powershell -ArgumentList @("-NoExit", "-Command", $BackendCmd)
Start-Process powershell -ArgumentList @("-NoExit", "-Command", $FrontendCmd)

Write-Host ""
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  Xanh-SM E-Mobility System dang khoi dong!" -ForegroundColor Green
Write-Host "  - Tram Khach Hang       : http://localhost:3000/" -ForegroundColor White
Write-Host "  - App Khach Hang        : http://localhost:3000/app" -ForegroundColor White
Write-Host "  - Quay Nhan Vien        : http://localhost:3000/staff" -ForegroundColor White
Write-Host "  - Cong Quan Tri Vien    : http://localhost:3000/admin" -ForegroundColor White
Write-Host "  - Backend API           : http://localhost:8090" -ForegroundColor Gray
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "Tai khoan mac dinh:" -ForegroundColor Yellow
Write-Host "  - Quan tri vien : admin / Admin@123"
Write-Host "  - Nhan vien     : nhanvien / Staff@123"
