# Systems Lab helpers for Windows PowerShell (no "make" needed)
# Usage examples (from repo root):
#   .\dev.ps1 up
#   .\dev.ps1 app-local
#   .\dev.ps1 bench ramp
#   .\dev.ps1 down

param(
  [Parameter(Position = 0)]
  [ValidateSet("up", "down", "app-local", "up-ha", "down-ha", "bench", "reset-stock", "help")]
  [string]$Command = "help",

  [Parameter(Position = 1)]
  [string]$Test = "ramp"
)

# Load-test knobs (optional). Set before calling bench, e.g.:
#   $env:VUS=10; $env:STOCK=20; $env:DURATION="30s"; .\dev.ps1 bench fixed

$Root = $PSScriptRoot
$Infra = Join-Path $Root "infra"
$V1 = Join-Path $Root "modules\01-flash-sale\v1"
$Load = Join-Path $Root "loadtests\01-flash-sale"
$BaseUrl = if ($env:BASE_URL) { $env:BASE_URL } else { "http://localhost:8088" }

# This project wants JDK 21+. Your Windows "Environment Variables" JAVA_HOME
# may point at JDK 17 (or wrongly at ...\bin). For THIS PowerShell window only,
# we prefer JDK 22 if it exists. That does NOT change the Windows GUI settings.
$jdk22 = "C:\Program Files\Java\jdk-22.0.1"
if (Test-Path $jdk22) {
  $env:JAVA_HOME = $jdk22
  $env:Path = "$jdk22\bin;" + $env:Path
  Write-Host "Using JAVA_HOME=$env:JAVA_HOME (for this window only)"
} elseif ($env:JAVA_HOME -like "*\bin") {
  Write-Host "WARNING: JAVA_HOME ends with \bin — it should be the JDK folder, e.g. C:\Program Files\Java\jdk-17"
}

switch ($Command) {
  "up" {
    Write-Host "Starting Postgres, Redis, Kafka, Prometheus, Grafana, cAdvisor..."
    docker compose -f "$Infra\docker-compose.yml" up -d postgres redis kafka prometheus grafana cadvisor
  }
  "down" {
    docker compose -f "$Infra\docker-compose.yml" --profile app --profile ha down
  }
  "up-ha" {
    Write-Host "HA mode: 2 app nodes + nginx LB on http://localhost:8088"
    Write-Host "STOP app-local first if it is using port 8088."
    Write-Host "Expect: v15 can oversell (JVM lock is per process); v2–v5 stay correct."
    docker compose -f "$Infra\docker-compose.yml" up -d postgres redis kafka prometheus grafana cadvisor
    docker compose -f "$Infra\docker-compose.yml" --profile ha up -d --build
  }
  "down-ha" {
    docker compose -f "$Infra\docker-compose.yml" --profile ha stop nginx flashsale-a flashsale-b
    docker compose -f "$Infra\docker-compose.yml" --profile ha rm -f nginx flashsale-a flashsale-b
  }
  "app-local" {
    Write-Host "JAVA_HOME=$env:JAVA_HOME"
    Write-Host "Starting Spring Boot on http://localhost:8088 ..."
    Write-Host "Portal:   http://localhost:8088/"
    Write-Host "Module 1: http://localhost:8088/modules/01-flash-sale/index.html"
    Write-Host "(Port 8080 is reserved by Jenkins on this PC — we use 8088.)"
    if ($env:SPRING_PROFILES_ACTIVE) {
      Write-Host "SPRING_PROFILES_ACTIVE=$($env:SPRING_PROFILES_ACTIVE)  (use 'v15' for JVM sync gate)"
    } else {
      Write-Host "Profile: none (v1 racy). For v1.5: `$env:SPRING_PROFILES_ACTIVE='v15'"
    }
    Set-Location $V1
    mvn spring-boot:run
  }
  "bench" {
    $script = Join-Path $Load "$Test.js"
    if (-not (Test-Path $script)) {
      Write-Host "Script not found: $script"
      Write-Host "Use: baseline | ramp | spike | soak | chaos"
      exit 1
    }

    # Prefer full path — freshly installed k6 often missing from PATH until terminal restart
    $k6Exe = $null
    foreach ($candidate in @(
        (Get-Command k6 -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source),
        "C:\Program Files\k6\k6.exe",
        "$env:LOCALAPPDATA\Programs\k6\k6.exe"
      )) {
      if ($candidate -and (Test-Path $candidate)) { $k6Exe = $candidate; break }
    }
    if (-not $k6Exe) {
      Write-Host "k6.exe not found. Install: winget install GrafanaLabs.k6 --source winget"
      Write-Host "Then CLOSE this terminal and open a new one."
      exit 1
    }

    $vus = if ($env:VUS) { $env:VUS } else { "" }
    $stock = if ($env:STOCK) { $env:STOCK } else { "" }
    $duration = if ($env:DURATION) { $env:DURATION } else { "" }
    $sleep = if ($env:SLEEP) { $env:SLEEP } else { "" }
    $version = if ($env:VERSION) { $env:VERSION } else { "v1" }

    Write-Host "Using k6: $k6Exe"
    Write-Host "Script:   $script"
    Write-Host "Target:   $BaseUrl"
    Write-Host "Lab:      VERSION=$version  (v1 | v15 | v2 | v3 | v4 | v45 | v5)"
    Write-Host "Knobs:    VUS=$vus STOCK=$stock DURATION=$duration SLEEP=$sleep"
    Write-Host "Running load test in THIS terminal (not an editor)..."
    Write-Host ""

    $k6Args = @("run", "-e", "BASE_URL=$BaseUrl", "-e", "VERSION=$version")
    if ($vus) { $k6Args += @("-e", "VUS=$vus") }
    if ($stock) { $k6Args += @("-e", "STOCK=$stock") }
    if ($duration) { $k6Args += @("-e", "DURATION=$duration") }
    if ($sleep) { $k6Args += @("-e", "SLEEP=$sleep") }
    $k6Args += $script

    & $k6Exe @k6Args
  }
  "reset-stock" {
    $version = if ($env:VERSION) { $env:VERSION } else { "v1" }
    curl.exe -s -X POST "$BaseUrl/api/lab/$version/product/reset" `
      -H "Content-Type: application/json" `
      -H "X-Lab-Client: curl" `
      -d '{"stock":100}'
    Write-Host ""
  }
  default {
    Write-Host @"
Systems Lab (PowerShell)

  .\dev.ps1 up           Start Docker infra (Postgres + Redis + Kafka + Grafana + ...)
  .\dev.ps1 app-local    Run ONE Java app on your machine (:8088)
                         Kafka from host: localhost:9092  topic flashsale.events
  .\dev.ps1 up-ha        2 app nodes + nginx LB on :8088 (stop app-local first)
  .\dev.ps1 down-ha      Stop only the HA app/nginx containers
  v1.5 JVM sync:         `$env:SPRING_PROFILES_ACTIVE='v15'; .\dev.ps1 app-local
  .\dev.ps1 bench fixed  Fixed N buyers (easiest to CONTROL)
  .\dev.ps1 bench ramp   Climb to VUS peak
  .\dev.ps1 bench spike  Sudden jump to VUS
  .\dev.ps1 reset-stock  Reset product stock to 100
  .\dev.ps1 down         Stop Docker (incl. HA / app profiles)

Control k6 "threads" (VUs = fake buyers) BEFORE bench:
  `$env:VUS = "1"        # how many buyers at once
  `$env:STOCK = "20"     # starting inventory
  `$env:DURATION = "30s" # how long (fixed/baseline)
  `$env:SLEEP = "0.05"   # pause between each buy per buyer

Recipes:
  `$env:VUS=1;  `$env:STOCK=20; `$env:DURATION="20s"; .\dev.ps1 bench fixed   # almost no race
  `$env:VUS=10; `$env:STOCK=20; `$env:DURATION="30s"; .\dev.ps1 bench fixed   # maybe drift
  `$env:VUS=50; `$env:STOCK=20; `$env:DURATION="30s"; .\dev.ps1 bench fixed   # should break

App race widener (other window, before app-local):
  `$env:FLASHSALE_RACE_WIDEN_MS = "5"
"@
  }
}
