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

# --- JDK: uu tien JDK 17, neu khong co thi dung JDK 21 (backend chay tot tren ca hai) ---
$JdkCandidates = @("C:\Program Files\Java\jdk-17", "C:\Program Files\Java\jdk-21")
$SelectedJdk = $JdkCandidates | Where-Object { Test-Path (Join-Path $_ "bin\java.exe") } | Select-Object -First 1
if ($SelectedJdk) {
    $env:JAVA_HOME = $SelectedJdk
    $env:Path = "$SelectedJdk\bin;$env:Path"
    Write-Host "      JAVA_HOME = $SelectedJdk" -ForegroundColor Gray
} elseif (-not $env:JAVA_HOME) {
    Write-Host "      Khong tim thay JDK 17/21 trong C:\Program Files\Java, dung 'java' tren PATH." -ForegroundColor Yellow
}

$JavaExe = if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    "$env:JAVA_HOME\bin\java.exe"
} else {
    "java"
}

# --- Maven: 'mvn' tren PATH, neu khong co thi tim trong ~/.m2/wrapper/dists (ban moi nhat) ---
$MvnCmd = (Get-Command mvn -ErrorAction SilentlyContinue | Select-Object -First 1).Source
if (-not $MvnCmd) {
    $WrapperDists = Join-Path $env:USERPROFILE ".m2\wrapper\dists"
    if (Test-Path $WrapperDists) {
        $MvnCmd = Get-ChildItem -Path $WrapperDists -Recurse -Filter "mvn.cmd" -ErrorAction SilentlyContinue |
            Sort-Object { $_.Directory.Parent.Name } -Descending |
            Select-Object -First 1 -ExpandProperty FullName
    }
}
if (-not $MvnCmd) {
    throw "Khong tim thay Maven (mvn tren PATH hoac ~/.m2/wrapper/dists). Vui long cai dat Maven 3.9+."
}
Write-Host "      Maven     = $MvnCmd" -ForegroundColor Gray

# --- Bien moi truong DEV (KHONG dung cho production) ---
# Khoa thiet bi Kiosk: Backend (KioskApiKeyFilter) va Next.js server (src/middleware.ts) phai dung CUNG mot gia tri.
# Gia tri mac dinh trung voi application-dev.yml. Trinh duyet khong bao gio nhin thay khoa nay.
if (-not $env:KIOSK_API_KEY) { $env:KIOSK_API_KEY = "xanh-sm-dev-kiosk-key-2026" }
if (-not $env:SPRING_PROFILES_ACTIVE) { $env:SPRING_PROFILES_ACTIVE = "dev" }
if (-not $env:BACKEND_URL) { $env:BACKEND_URL = "http://127.0.0.1:8090" }

function ConvertTo-PsLiteral([string]$Value) {
    return "'" + ($Value -replace "'", "''") + "'"
}

Write-Host "[2/3] Bien dich Spring Boot Backend & tao classpath..." -ForegroundColor Cyan
$BackendDir = Join-Path $RepoRoot "backend"
& $MvnCmd -f (Join-Path $BackendDir "pom.xml") compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt" -q
if ($LASTEXITCODE -ne 0) {
    throw "Bien dich Spring Boot Backend that bai. Vui long kiem tra JDK 17/21 & Maven."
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
`$env:JAVA_HOME = $(ConvertTo-PsLiteral $env:JAVA_HOME)
`$env:SPRING_PROFILES_ACTIVE = $(ConvertTo-PsLiteral $env:SPRING_PROFILES_ACTIVE)
`$env:KIOSK_API_KEY = $(ConvertTo-PsLiteral $env:KIOSK_API_KEY)
`$cp = (Get-Content -Raw -Path 'target\cp.txt').Trim()
`$fullCp = "target\classes;..\build\applet-classes;`$cp;D:\JavaCard\lib\jcardsim-3.0.4.jar"
& '$JavaExe' -cp `$fullCp com.xanhsm.XanhSmApplication
"@

$FrontendCmd = @"
`$Host.UI.RawUI.WindowTitle = 'Xanh-SM Frontend (:3000)'
Set-Location '$RepoRoot'
`$env:BACKEND_URL = $(ConvertTo-PsLiteral $env:BACKEND_URL)
`$env:KIOSK_API_KEY = $(ConvertTo-PsLiteral $env:KIOSK_API_KEY)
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
Write-Host "Tai khoan mac dinh (CHI profile dev; ngoai dev se bi vo hieu hoa/doi mat khau tu dong):" -ForegroundColor Yellow
Write-Host "  - Quan tri vien : admin / Admin@123"
Write-Host "  - Nhan vien     : nhanvien / Staff@123"
