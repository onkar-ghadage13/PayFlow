param(
    [switch]$Build,
    [switch]$Background,
    [switch]$UseWorkspaceMysql
)

$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$logRoot = Join-Path $projectRoot 'data\logs'
$maven = 'C:\Users\Shree\apache-maven-3.9.16\bin\mvn.cmd'
$mysqlHome = 'C:\Program Files\MySQL\MySQL Server 8.0'
$mysqlBin = Join-Path $mysqlHome 'bin'
$workspaceMysqlData = Join-Path $projectRoot 'data\mysql-local-v2'
$kafkaRoot = Join-Path $projectRoot 'data\kafka-install\kafka_2.13-4.3.1'
$kafkaConfigTemplate = Join-Path $projectRoot 'data\kafka-install\payflow-kafka.properties'
$kafkaConfig = Join-Path $projectRoot 'data\kafka-install\payflow-kafka-local.properties'

$java17 = @(
    'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.8-hotspot',
    'C:\Program Files\Java\jdk-17',
    'C:\Users\Shree\.jdks\jdk-17'
) | Where-Object { Test-Path (Join-Path $_ 'bin\java.exe') } | Select-Object -First 1
if (!$java17) { throw 'Java 17 is required. Install a JDK 17 before launching Payment Service.' }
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

function Wait-Port([int]$Port, [string]$Name, [int]$Seconds = 180) {
    for ($i = 0; $i -lt $Seconds; $i++) {
        if (Test-Port $Port) { Write-Host "Ready: $Name on $Port" -ForegroundColor Green; return }
        Start-Sleep -Seconds 1
    }
    throw "$Name did not open port $Port within $Seconds seconds."
}

function Test-PayflowPaymentMysql([int]$Port) {
    $mysql = Join-Path $mysqlBin 'mysql.exe'
    if (!(Test-Path $mysql)) { return $false }
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $mysql --protocol=tcp --host=127.0.0.1 "--port=$Port" --user=payflow_payment_migrator --password=payflow-payment-migrator-local --database=payflow_payments --execute="SELECT 1" *> $null
        return $LASTEXITCODE -eq 0
    } catch { return $false }
    finally { $ErrorActionPreference = $prev }
}

if (Test-Port 8086) {
    throw 'Port 8086 is already in use. Stop the existing Payment Service process before running it separately.'
}

# Detect or start MySQL (preferring provisioned 3306, falling back to isolated workspace 3307)
$dbPort = 3306
if ($UseWorkspaceMysql -or !(Test-Port 3306) -or !(Test-PayflowPaymentMysql 3306)) {
    $dbPort = 3307
    if (!(Test-Port $dbPort)) {
        $mysqld = Join-Path $mysqlBin 'mysqld.exe'
        if (!(Test-Path (Join-Path $workspaceMysqlData 'mysql.ibd'))) {
            New-Item -ItemType Directory -Force -Path $workspaceMysqlData | Out-Null
            Push-Location $mysqlHome
            try { & '.\bin\mysqld.exe' --no-defaults --initialize-insecure --basedir=. "--datadir=$workspaceMysqlData" --console 2>&1 | Out-Null } finally { Pop-Location }
        }
        Start-Process -FilePath $mysqld -ArgumentList @('--no-defaults','--basedir=.',"--datadir=$workspaceMysqlData","--port=$dbPort",'--bind-address=127.0.0.1','--mysqlx=OFF','--console') -WorkingDirectory $mysqlHome -RedirectStandardOutput (Join-Path $logRoot 'mysql-local.out.log') -RedirectStandardError (Join-Path $logRoot 'mysql-local.err.log') -WindowStyle Hidden | Out-Null
        Wait-Port $dbPort 'MySQL' 45
        $mysql = Join-Path $mysqlBin 'mysql.exe'
        $bootstrap = Join-Path $projectRoot 'mysql\migration\local-bootstrap.sql'
        & $mysql --protocol=tcp --host=127.0.0.1 "--port=$dbPort" --user=root "--execute=source $($bootstrap -replace '\\','/')"
    }
}

# Start Kafka if not already running
if (!(Test-Port 29092)) {
    $kafkaData = Join-Path $projectRoot 'data\kafka-payflow-local-v2'
    $meta = Join-Path $kafkaData 'meta.properties'
    (Get-Content $kafkaConfigTemplate) -replace '^log\.dirs=.*$', "log.dirs=$($kafkaData -replace '\\','/')" -replace '^advertised\.listeners=.*$', 'advertised.listeners=PLAINTEXT://127.0.0.1:29092' -replace '^controller\.quorum\.bootstrap\.servers=.*$', 'controller.quorum.bootstrap.servers=127.0.0.1:29093' | Set-Content -Encoding Ascii $kafkaConfig
    if (!(Test-Path $meta)) {
        $kafkaClasspath = Join-Path $kafkaRoot 'libs\*'
        $clusterId = (& $javaExe -cp $kafkaClasspath kafka.tools.StorageTool random-uuid | Select-Object -Last 1).Trim()
        New-Item -ItemType Directory -Force -Path $kafkaData | Out-Null
        & $javaExe -cp $kafkaClasspath kafka.tools.StorageTool format --standalone -t $clusterId -c $kafkaConfig
    }
    $kafkaLogConfig = 'file:' + ((Join-Path $kafkaRoot 'config\log4j2.yaml') -replace '\\', '/')
    Start-Process -FilePath $javaExe -ArgumentList @('-Xms64M','-Xmx384M','-XX:+UseSerialGC','-XX:ActiveProcessorCount=2', "-Dlog4j2.configurationFile=$kafkaLogConfig", '-cp', (Join-Path $kafkaRoot 'libs\*'), 'kafka.Kafka', $kafkaConfig) -WorkingDirectory $kafkaRoot -RedirectStandardOutput (Join-Path $logRoot 'kafka.out.log') -RedirectStandardError (Join-Path $logRoot 'kafka.err.log') -WindowStyle Hidden | Out-Null
    Wait-Port 29092 'Kafka broker' 120
}

$jarPath = Join-Path $projectRoot 'payment-service\target\payment-service-0.1.0.jar'
if ($Build -or !(Test-Path $jarPath)) {
    Write-Host 'Building payment-service...' -ForegroundColor Cyan
    Push-Location $projectRoot
    try { & $maven -B -pl payment-service package } finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { throw 'payment-service build failed.' }
}

$env:DB_HOST = '127.0.0.1'
$env:DB_PORT = "$dbPort"
$env:DB_NAME = 'payflow_payments'
$env:DB_USER = 'payflow_payment'
$env:DB_PASSWORD = 'payflow-payment-local'
$env:MIGRATION_DB_USER = 'payflow_payment_migrator'
$env:MIGRATION_DB_PASSWORD = 'payflow-payment-migrator-local'
$env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:29092'
$env:PAYFLOW_JWT_SECRET = 'local-development-secret-key-change-before-deployment-2026'
$env:PAYFLOW_INTERNAL_TOKEN = 'local-internal-token-change-before-deployment'
$env:WALLET_SERVICE_URL = 'http://127.0.0.1:8084'
$env:USER_SERVICE_URL = 'http://127.0.0.1:8083'
Remove-Item Env:\SERVER_PORT -ErrorAction SilentlyContinue

Write-Host "Starting Payment Service separately on http://127.0.0.1:8086 (MySQL $dbPort, Kafka 29092)..." -ForegroundColor Cyan

if ($Background) {
    $stdout = Join-Path $logRoot 'payment-service.out.log'
    $stderr = Join-Path $logRoot 'payment-service.err.log'
    $proc = Start-Process -FilePath $javaExe -ArgumentList @('-Xms32M','-Xmx256M','-XX:+UseSerialGC','-XX:ActiveProcessorCount=2','-jar', $jarPath) -WorkingDirectory $projectRoot -RedirectStandardOutput $stdout -RedirectStandardError $stderr -WindowStyle Hidden -PassThru
    Wait-Port 8086 'Payment Service' 120
    Write-Host "Payment Service running in background (PID $($proc.Id)). Logs: data\logs\payment-service.out.log" -ForegroundColor Green
} else {
    & $javaExe -Xms32M -Xmx256M -XX:+UseSerialGC -XX:ActiveProcessorCount=2 -jar $jarPath
}
