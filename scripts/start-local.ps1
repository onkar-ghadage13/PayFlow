param(
    [switch]$SkipBuild,
    [switch]$ProvisionDatabase,
    [switch]$UseWorkspaceMysql,
    [switch]$SkipPaymentService,
    [switch]$SkipRunning,
    [string[]]$SkipServices = @(),
    [switch]$KeepRunning,
    [string]$MysqlRootUser = 'root'
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$logRoot = Join-Path $projectRoot 'data\logs'
$kafkaRoot = Join-Path $projectRoot 'data\kafka-install\kafka_2.13-4.3.1'
$kafkaConfigTemplate = Join-Path $projectRoot 'data\kafka-install\payflow-kafka.properties'
$kafkaConfig = Join-Path $projectRoot 'data\kafka-install\payflow-kafka-local.properties'
$maven = 'C:\Users\Shree\apache-maven-3.9.16\bin\mvn.cmd'
$mysqlHome = 'C:\Program Files\MySQL\MySQL Server 8.0'
$mysqlBin = Join-Path $mysqlHome 'bin'
$workspaceMysqlData = Join-Path $projectRoot 'data\mysql-local-v2'
$workspaceMysqlPort = 3307
$ports = @(8087, 8081, 8082, 8083, 8084, 8085, 8086, 5173, 29092)
$launchedProcesses = [System.Collections.Generic.List[System.Diagnostics.Process]]::new()

# This repository targets Java 17. IntelliJ on this machine was configured for 26,
# so prefer an installed Java 17 explicitly for both Maven and every launched service.
$java17 = @(
    'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.8-hotspot',
    'C:\Program Files\Java\jdk-17',
    'C:\Users\Shree\.jdks\jdk-17'
) | Where-Object { Test-Path (Join-Path $_ 'bin\java.exe') } | Select-Object -First 1
if (!$java17) { throw 'Java 17 is required. Install a JDK 17 and set JAVA_HOME before launching PayFlow.' }
$env:JAVA_HOME = $java17
$env:Path = (Join-Path $java17 'bin') + ';' + $env:Path
$javaExe = Join-Path $java17 'bin\java.exe'

New-Item -ItemType Directory -Force -Path $logRoot | Out-Null

function Test-Port([int]$Port) {
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        $task = $client.ConnectAsync('127.0.0.1', $Port)
        return $task.Wait(400) -and $client.Connected
    } catch { return $false }
    finally { $client.Dispose() }
}

function Wait-Port([int]$Port, [string]$Name, [int]$Seconds = 240, [System.Diagnostics.Process]$Process = $null, [string]$LogPath = $null) {
    for ($i = 0; $i -lt $Seconds; $i++) {
        if (Test-Port $Port) { Write-Host "Ready: $Name on $Port" -ForegroundColor Green; return }
        if ($Process -and $Process.HasExited) {
            if ($LogPath -and (Test-Path $LogPath)) { Get-Content $LogPath -Tail 30 }
            throw "$Name exited before opening port $Port. Review the log above and data\logs."
        }
        if (($i + 1) % 30 -eq 0) { Write-Host "Still starting $Name... ($($i + 1)s)" -ForegroundColor DarkYellow }
        Start-Sleep -Seconds 1
    }
    if ($LogPath -and (Test-Path $LogPath)) { Get-Content $LogPath -Tail 30 }
    throw "$Name did not open port $Port within $Seconds seconds. See data\logs for startup output."
}

function Test-PayflowMysql([int]$Port) {
    $mysql = Join-Path $mysqlBin 'mysql.exe'
    if (!(Test-Path $mysql)) { return $false }
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $mysql --protocol=tcp --host=127.0.0.1 "--port=$Port" --user=payflow_user_migrator --password=payflow-user-migrator-local --database=payflow_users --execute="SELECT 1" *> $null
        return $LASTEXITCODE -eq 0
    } catch { return $false }
    finally { $ErrorActionPreference = $prev }
}

Write-Host 'PayFlow local launcher' -ForegroundColor Cyan
Write-Host "Project: $projectRoot"

if (!(Test-Path $maven)) { throw "Maven not found at $maven. Install Maven 3.9+ or edit the path in scripts/start-local.ps1." }
if (!(Test-Path (Join-Path $projectRoot 'frontend\node_modules'))) { throw 'Frontend dependencies are missing. Run: cd frontend; npm install' }
if (!(Test-Path (Join-Path $projectRoot 'frontend\node_modules\vite\bin\vite.js'))) { throw 'Vite executable is missing. Run: cd frontend; npm install' }
if (!(Test-Path $kafkaRoot)) { throw "Kafka 4.3.1 is missing from $kafkaRoot. Extract the downloaded Kafka archive there first." }
if (!(Test-Path (Join-Path $mysqlBin 'mysqld.exe'))) { throw "MySQL Server 8.0 is missing from $mysqlHome." }

$prevErrPref = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$javaVersion = (& (Join-Path $java17 'bin\java.exe') -version 2>&1 | Select-Object -First 1).ToString()
$ErrorActionPreference = $prevErrPref
Write-Host "Java: $javaVersion"

$skipSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::OrdinalIgnoreCase)
foreach ($name in $SkipServices) { if ($name) { [void]$skipSet.Add($name.Trim()) } }
if ($SkipPaymentService) { [void]$skipSet.Add('Payment Service') }

$apps = @(
    @{ Name='Compatibility API'; Port=8087; Jar='backend/target/payflow-0.1.0.jar' },
    @{ Name='User Service'; Port=8083; Jar='user-service/target/user-service-0.1.0.jar' },
    @{ Name='Wallet Service'; Port=8084; Jar='wallet-service/target/wallet-service-0.1.0.jar' },
    @{ Name='Transaction Service'; Port=8085; Jar='transaction-service/target/transaction-service-0.1.0.jar' },
    @{ Name='Payment Service'; Port=8086; Jar='payment-service/target/payment-service-0.1.0.jar' },
    @{ Name='Notification Service'; Port=8081; Jar='notification-service/target/notification-service-0.1.0.jar' },
    @{ Name='Insights Service'; Port=8082; Jar='insights-service/target/insights-service-0.1.0.jar' }
)

$portsToCheck = @($apps | Where-Object { !$skipSet.Contains($_.Name) } | ForEach-Object { $_.Port }) + @(5173)
$occupied = @($portsToCheck | Where-Object { Test-Port $_ })
if ($occupied.Count -gt 0 -and !$SkipRunning) {
    $listeners = foreach ($port in $occupied) {
        $owner = Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty OwningProcess
        if ($owner) { "${port}: PID $owner" } else { "${port}: already in use" }
    }
    throw "Required PayFlow ports are already occupied: $($listeners -join ', '). Stop those apps in IntelliJ/Task Manager, or pass -SkipRunning / -SkipPaymentService. Nothing was stopped automatically."
}

# Prefer an already-running provisioned MySQL on 3306 unless -UseWorkspaceMysql is set.
# Otherwise use a separate, loopback-only MySQL datadir under data/ at 3307; the installed data is untouched.
$dbPort = 3306
$workspaceMysql = $false
if (!$UseWorkspaceMysql -and !(Test-Port $dbPort)) {
    try { Start-Service -Name 'MySQL80' -ErrorAction Stop } catch { Write-Host 'MySQL80 service is unavailable here; using the isolated local MySQL instance.' -ForegroundColor Yellow }
}
if ($UseWorkspaceMysql -or !(Test-Port $dbPort) -or (!$ProvisionDatabase -and !(Test-PayflowMysql $dbPort))) {
    if (!$UseWorkspaceMysql -and (Test-Port 3306)) {
        Write-Host 'MySQL on 3306 is not provisioned for PayFlow; using the isolated workspace MySQL instance on 3307.' -ForegroundColor Yellow
    }
    $dbPort = $workspaceMysqlPort
    if (!(Test-Port $dbPort)) {
        $workspaceMysql = $true
        $mysqld = Join-Path $mysqlBin 'mysqld.exe'
        if (!(Test-Path (Join-Path $workspaceMysqlData 'mysql.ibd'))) {
            New-Item -ItemType Directory -Force -Path $workspaceMysqlData | Out-Null
            Write-Host "Initializing a fresh MySQL data directory under $workspaceMysqlData. The installed MySQL data is preserved." -ForegroundColor Cyan
            Push-Location $mysqlHome
            try { & '.\bin\mysqld.exe' --no-defaults --initialize-insecure --basedir=. "--datadir=$workspaceMysqlData" --console 2>&1 | Tee-Object -FilePath (Join-Path $logRoot 'mysql-local-init.log') } finally { Pop-Location }
            if ($LASTEXITCODE -ne 0) { throw 'Could not initialize the isolated MySQL data directory; see data/logs/mysql-local-init.log.' }
        }
        $mysqlOut = Join-Path $logRoot 'mysql-local.out.log'
        $mysqlErr = Join-Path $logRoot 'mysql-local.err.log'
        $mysqlProcess = Start-Process -FilePath $mysqld -ArgumentList @('--no-defaults','--basedir=.',"--datadir=$workspaceMysqlData","--port=$dbPort",'--bind-address=127.0.0.1','--mysqlx=OFF','--console') -WorkingDirectory $mysqlHome -RedirectStandardOutput $mysqlOut -RedirectStandardError $mysqlErr -WindowStyle Hidden -PassThru
        $launchedProcesses.Add($mysqlProcess)
        Wait-Port $dbPort 'MySQL' 45
    } else {
        Write-Host "Using already-running workspace MySQL on $dbPort." -ForegroundColor Green
    }
}
$env:DB_HOST = '127.0.0.1'
$env:DB_PORT = "$dbPort"

if ($ProvisionDatabase -or $workspaceMysql) {
    $mysql = Join-Path $mysqlBin 'mysql.exe'
    $bootstrap = Join-Path $projectRoot 'mysql\migration\local-bootstrap.sql'
    if (!(Test-Path $mysql)) { throw "mysql.exe not found at $mysql" }
    Write-Host 'Provisioning PayFlow schemas and local service accounts. Existing records are preserved.' -ForegroundColor Yellow
    $prevErrPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    if ($workspaceMysql) {
        & $mysql --protocol=tcp --host=127.0.0.1 "--port=$dbPort" --user=root "--execute=source $($bootstrap -replace '\\','/')"
    } else {
        & $mysql --protocol=tcp --host=127.0.0.1 "--port=$dbPort" "--user=$MysqlRootUser" --password "--execute=source $($bootstrap -replace '\\','/')"
    }
    $ErrorActionPreference = $prevErrPref
    if ($LASTEXITCODE -ne 0) { throw 'MySQL provisioning failed. Check the MySQL root credentials and data/logs output.' }
}

# Start a local single-node Kafka KRaft broker. Format its storage only on the first run.
if (!(Test-Port 29092)) {
    $kafkaData = Join-Path $projectRoot 'data\kafka-payflow-local-v2'
    $meta = Join-Path $kafkaData 'meta.properties'
    if (!(Test-Path $kafkaConfigTemplate)) { throw "Kafka config is missing: $kafkaConfigTemplate" }
    (Get-Content $kafkaConfigTemplate) -replace '^log\.dirs=.*$', "log.dirs=$($kafkaData -replace '\\','/')" -replace '^advertised\.listeners=.*$', 'advertised.listeners=PLAINTEXT://127.0.0.1:29092' -replace '^controller\.quorum\.bootstrap\.servers=.*$', 'controller.quorum.bootstrap.servers=127.0.0.1:29093' | Set-Content -Encoding Ascii $kafkaConfig
    if (!(Test-Path $meta)) {
        # The Kafka Windows .bat scripts expand 100+ JAR paths and exceed cmd.exe's line limit.
        # Java's wildcard classpath avoids that failure for the binary distribution.
        $kafkaClasspath = Join-Path $kafkaRoot 'libs\*'
        $clusterId = (& $javaExe -cp $kafkaClasspath kafka.tools.StorageTool random-uuid | Select-Object -Last 1).Trim()
        if ($LASTEXITCODE -ne 0 -or !$clusterId) { throw 'Could not generate Kafka cluster ID. Check Java and Kafka files.' }
        New-Item -ItemType Directory -Force -Path $kafkaData | Out-Null
        & $javaExe -cp $kafkaClasspath kafka.tools.StorageTool format --standalone -t $clusterId -c $kafkaConfig
        if ($LASTEXITCODE -ne 0) { throw 'Kafka storage formatting failed; see the message above.' }
    }
    $kafkaOut = Join-Path $logRoot 'kafka.out.log'
    $kafkaErr = Join-Path $logRoot 'kafka.err.log'
    $kafkaLogConfig = 'file:' + ((Join-Path $kafkaRoot 'config\log4j2.yaml') -replace '\\', '/')
    $kafkaProcess = Start-Process -FilePath $javaExe -ArgumentList @('-Xms64M','-Xmx384M','-XX:+UseSerialGC','-XX:ActiveProcessorCount=2', "-Dlog4j2.configurationFile=$kafkaLogConfig", '-cp', (Join-Path $kafkaRoot 'libs\*'), 'kafka.Kafka', $kafkaConfig) -WorkingDirectory $kafkaRoot -RedirectStandardOutput $kafkaOut -RedirectStandardError $kafkaErr -WindowStyle Hidden -PassThru
    $launchedProcesses.Add($kafkaProcess)
    Wait-Port 29092 'Kafka broker' 120 $kafkaProcess $kafkaOut
} else { Write-Host 'Kafka already running on 29092.' -ForegroundColor Green }

if (!$SkipBuild) {
    Write-Host 'Building and testing all Spring Boot applications...' -ForegroundColor Cyan
    Push-Location $projectRoot
    try { & $maven -B package } finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed. Fix the first compilation/package error shown above.' }
}

$env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:29092'
$env:PAYFLOW_JWT_SECRET = 'local-development-secret-key-change-before-deployment-2026'
$env:PAYFLOW_INTERNAL_TOKEN = 'local-internal-token-change-before-deployment'
$env:WALLET_SERVICE_URL = 'http://127.0.0.1:8084'
$env:USER_SERVICE_URL = 'http://127.0.0.1:8083'
$env:MIGRATION_DB_USER = 'payflow_user_migrator'
$env:MIGRATION_DB_PASSWORD = 'payflow-user-migrator-local'

foreach ($app in $apps) {
    if ($skipSet.Contains($app.Name)) {
        Write-Host "Skipped: $($app.Name) (port $($app.Port)) - run separately." -ForegroundColor Yellow
        continue
    }
    if (Test-Port $app.Port) {
        Write-Host "Already running: $($app.Name) on $($app.Port) (skipping launch)." -ForegroundColor Yellow
        continue
    }
    if ($app.Port -eq 8087) { $env:SERVER_PORT = '8087' } else { Remove-Item Env:\SERVER_PORT -ErrorAction SilentlyContinue }
    switch ($app.Port) {
        8083 { $env:MIGRATION_DB_USER = 'payflow_user_migrator'; $env:MIGRATION_DB_PASSWORD = 'payflow-user-migrator-local' }
        8084 { $env:MIGRATION_DB_USER = 'payflow_wallet_migrator'; $env:MIGRATION_DB_PASSWORD = 'payflow-wallet-migrator-local' }
        8085 { $env:MIGRATION_DB_USER = 'payflow_transaction_migrator'; $env:MIGRATION_DB_PASSWORD = 'payflow-transaction-migrator-local' }
        8086 { $env:MIGRATION_DB_USER = 'payflow_payment_migrator'; $env:MIGRATION_DB_PASSWORD = 'payflow-payment-migrator-local' }
        default { if ($app.Port -ne 8083) { Remove-Item Env:\MIGRATION_DB_USER,Env:\MIGRATION_DB_PASSWORD -ErrorAction SilentlyContinue } }
    }
    $jarPath = Join-Path $projectRoot $app.Jar
    if (!(Test-Path $jarPath)) { throw "Missing $jarPath. Run this script without -SkipBuild." }
    $stdout = Join-Path $logRoot ("{0}.out.log" -f ($app.Name -replace ' ', '-').ToLower())
    $stderr = Join-Path $logRoot ("{0}.err.log" -f ($app.Name -replace ' ', '-').ToLower())
    $serviceProcess = Start-Process -FilePath $javaExe -ArgumentList @('-Xms32M','-Xmx256M','-XX:+UseSerialGC','-XX:ActiveProcessorCount=2','-jar', $jarPath) -WorkingDirectory $projectRoot -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
    $launchedProcesses.Add($serviceProcess)
    Write-Host "Starting $($app.Name)..."
    Wait-Port $app.Port $app.Name 240 $serviceProcess $stdout
}

if (!(Test-Port 5173)) {
    $frontendOut = Join-Path $logRoot 'frontend.out.log'
    $frontendErr = Join-Path $logRoot 'frontend.err.log'
    $nodeExe = (Get-Command node.exe -ErrorAction Stop).Source
    $viteCli = Join-Path $projectRoot 'frontend\node_modules\vite\bin\vite.js'
    $frontendProcess = Start-Process -FilePath $nodeExe -ArgumentList @($viteCli, '--host', '127.0.0.1') -WorkingDirectory (Join-Path $projectRoot 'frontend') -RedirectStandardOutput $frontendOut -RedirectStandardError $frontendErr -WindowStyle Hidden -PassThru
    $launchedProcesses.Add($frontendProcess)
    Wait-Port 5173 'Frontend (Vite)' 30
} else {
    Write-Host 'Already running: Frontend (Vite) on 5173 (skipping launch).' -ForegroundColor Yellow
}

Write-Host ''
Write-Host 'PayFlow is running: http://localhost:5173' -ForegroundColor Green
Write-Host 'Service logs: data\logs\*.log'
Write-Host "MySQL Workbench: 127.0.0.1:$dbPort (workspace-only instance is loopback-bound; root has no password)."
if ($KeepRunning) {
    Write-Host 'Launcher monitor is active. Keep this terminal open while verifying the app; press Ctrl+C to exit the monitor.' -ForegroundColor Yellow
    while ($true) {
        Start-Sleep -Seconds 5
        $dead = @($launchedProcesses | Where-Object { $_.HasExited })
        if ($dead.Count -gt 0) {
            Write-Host "A launched process exited (PID $($dead[0].Id)); inspect data\logs for its error." -ForegroundColor Red
            break
        }
    }
}
