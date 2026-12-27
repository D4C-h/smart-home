param([string]$Jar='backend/target/smart-home-1.0.jar')
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$demo=Join-Path $root '.runtime/next-preview'
New-Item -ItemType Directory -Force $demo | Out-Null
if (!(Test-Path "$PSScriptRoot/dist/index.html")) {throw 'Build frontend-next first'}
$credentials=Get-Content -Raw "$root/.runtime/accounts.json" | ConvertFrom-Json
$env:SMART_HOME_ADMIN_PASSWORD=$credentials.admin
$env:SMART_HOME_MEMBER_PASSWORD=$credentials.member
$env:SPRING_WEB_RESOURCES_STATIC_LOCATIONS=([uri]"$PSScriptRoot/dist/").AbsoluteUri
$env:SPRING_CONFIG_IMPORT='optional:file:./backend/.env.local[.properties]'
$env:SPRING_DATASOURCE_URL='jdbc:h2:file:./.runtime/next-preview/home;MODE=MySQL'
$env:SPRING_DATASOURCE_USERNAME='sa'
$env:SPRING_DATASOURCE_PASSWORD=''
$env:SMART_HOME_SEED='demo'
$process=Start-Process java.exe -ArgumentList @('-jar',$Jar,'--server.port=8188','--server.address=127.0.0.1') -WorkingDirectory $root -WindowStyle Hidden -RedirectStandardOutput "$demo/server.log" -RedirectStandardError "$demo/errors.log" -PassThru
$process.Id | Set-Content "$demo/server.pid"
Write-Output "http://127.0.0.1:8188/index.html"
