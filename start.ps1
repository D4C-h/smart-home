$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$runtime = Join-Path $PSScriptRoot '.runtime'
New-Item -ItemType Directory -Force $runtime | Out-Null
$accounts = Join-Path $runtime 'accounts.json'
if (!(Test-Path $accounts)) {
    @{admin=[guid]::NewGuid().ToString('N').Substring(0,16); member=[guid]::NewGuid().ToString('N').Substring(0,16)} | ConvertTo-Json | Set-Content $accounts
}
$credentials = Get-Content -Raw $accounts | ConvertFrom-Json
$env:SMART_HOME_ADMIN_PASSWORD = $credentials.admin
$env:SMART_HOME_MEMBER_PASSWORD = $credentials.member
if (!$env:SMART_HOME_DB_URL) {
    $mysql = Get-Command mysqld.exe -ErrorAction SilentlyContinue
    $mysqlExe = if ($mysql) { $mysql.Source } else { "$env:ProgramFiles/MySQL/MySQL Server 8.0/bin/mysqld.exe" }
    if (Test-Path $mysqlExe) {
        $data = Join-Path $runtime 'mysql'
        $env:SMART_HOME_DB_URL = 'jdbc:mysql://127.0.0.1:33316/smart_home?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC'
        $env:SMART_HOME_DB_USER = 'homeapp'
        $secret = Join-Path $runtime 'db.pass'
        if (!(Test-Path $secret)) { [guid]::NewGuid().ToString('N') | Set-Content $secret }
        $env:SMART_HOME_DB_PASSWORD = (Get-Content -Raw $secret).Trim()
        if (!(Test-Path "$data/mysql")) {
            New-Item -ItemType Directory -Force $data | Out-Null
            & $mysqlExe --no-defaults --initialize-insecure "--datadir=$data"
            if ($LASTEXITCODE) { throw 'MySQL initialization failed' }
        }
        if (!(Get-NetTCPConnection -LocalPort 33316 -State Listen -ErrorAction SilentlyContinue)) {
            $init = Join-Path $runtime 'bootstrap.sql'
            $rootPass = [guid]::NewGuid().ToString('N')
            @("ALTER USER 'root'@'localhost' IDENTIFIED BY '$rootPass';","CREATE DATABASE IF NOT EXISTS smart_home CHARACTER SET utf8mb4;","CREATE USER IF NOT EXISTS 'homeapp'@'localhost' IDENTIFIED BY '$env:SMART_HOME_DB_PASSWORD';","GRANT ALL ON smart_home.* TO 'homeapp'@'localhost';") | Set-Content -Encoding ascii $init
            Start-Process $mysqlExe -ArgumentList @('--no-defaults','--standalone','--console','--datadir=.','--port=33316','--bind-address=127.0.0.1','--mysqlx=OFF','--init-file=../bootstrap.sql') -WorkingDirectory $data -WindowStyle Hidden -RedirectStandardError "$runtime/mysql.err" -RedirectStandardOutput "$runtime/mysql.out"
            for ($i=0;$i -lt 30;$i++) { if(Get-NetTCPConnection -LocalPort 33316 -State Listen -ErrorAction SilentlyContinue){break};Start-Sleep -Seconds 1 }
            if (!(Get-NetTCPConnection -LocalPort 33316 -State Listen -ErrorAction SilentlyContinue)) {throw 'MySQL did not start. See .runtime/mysql.err'}
        }
    }
}
if (!(Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue)) {
    $mvn = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    $maven = if ($mvn){$mvn.Source}else{(Get-ChildItem 'E:/Program Files/JetBrains/*/plugins/maven/lib/maven3/bin/mvn.cmd' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName}
    if (!$maven) { throw 'Install Maven and add mvn.cmd to PATH' }
    & $maven -q -f backend/pom.xml clean package
    if ($LASTEXITCODE) { throw 'Backend build failed' }
    $jdkJava = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' }
    $java = if ($jdkJava -and (Test-Path -LiteralPath $jdkJava)) { $jdkJava } else { (Get-Command java.exe -ErrorAction Stop).Source }
    Start-Process $java -ArgumentList @('-jar','target/smart-home-1.0.jar') -WorkingDirectory "$PSScriptRoot/backend" -WindowStyle Hidden -RedirectStandardOutput "$runtime/backend.log" -RedirectStandardError "$runtime/backend.err"
}
if (!(Get-NetTCPConnection -LocalPort 5173 -State Listen -ErrorAction SilentlyContinue)) {
    Push-Location frontend
    try { if (!(Test-Path node_modules/vite)){npm.cmd ci;if($LASTEXITCODE){throw 'npm ci failed'}}
        Start-Process node -ArgumentList @('node_modules/vite/bin/vite.js','--host','127.0.0.1','--port','5173','--strictPort') -WorkingDirectory (Get-Location).Path -WindowStyle Hidden
    } finally {Pop-Location}
}
for ($i=0;$i -lt 30;$i++) {
    try { $check=Invoke-WebRequest 'http://127.0.0.1:8080/api/session' -SkipHttpErrorCheck -NoProxy -TimeoutSec 2
          if ($check.StatusCode -eq 401 -or $check.StatusCode -eq 200) { break } } catch {}
    Start-Sleep -Seconds 1
}
if ($i -eq 30) {throw 'Backend did not start. See .runtime/backend.log'}
Write-Output "http://127.0.0.1:5173/  Accounts: $accounts"
