$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$psql = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\psql.exe'
if (!(Test-Path $psql)) { $psql=(Get-Command psql.exe).Source }
foreach ($port in @(3000,8080)) {
 if(Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue){throw "Port $port in use. Stop the previous server first."}
}
$secure=Read-Host "Local PostgreSQL password for postgres" -AsSecureString
$env:PGPASSWORD=[Net.NetworkCredential]::new("",$secure).Password
try {
 $db = & $psql -X -w -h localhost -U postgres -d postgres -At -c "SELECT datname FROM pg_database WHERE datname='fincore_preview'"
 if ($LASTEXITCODE -ne 0) {throw "PostgreSQL login failed."}
 if (!$db) {
  & $psql -X -w -h localhost -U postgres -d postgres -c "CREATE DATABASE fincore_preview"
  if ($LASTEXITCODE -ne 0) {throw "Cannot create preview database."}
 }
} finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
$env:FINCORE_API_URL='http://127.0.0.1:8080'
$env:FINCORE_APP_ORIGIN='http://localhost:3000'
foreach ($name in 'JWT_SECRET','DB_PASSWORD','SPRING_DATASOURCE_PASSWORD','SPRING_FLYWAY_PASSWORD','RESEND_API_KEY','TWILIO_AUTH_TOKEN') {
 [Environment]::SetEnvironmentVariable($name,$null,'Process')
}
Start-Process powershell.exe -WorkingDirectory "$PSScriptRoot\frontend" -ArgumentList '-NoExit','-Command','npm.cmd ci --no-fund --no-audit; if ($LASTEXITCODE -eq 0) { npm.cmd run dev -- --hostname 127.0.0.1 }'
$env:DB_USERNAME='postgres'
$env:DB_PASSWORD=[Net.NetworkCredential]::new("",$secure).Password
$secure.Dispose()
$env:SPRING_DATASOURCE_URL='jdbc:postgresql://localhost:5432/fincore_preview'
$env:SPRING_DATASOURCE_USERNAME=$env:DB_USERNAME
$env:SPRING_DATASOURCE_PASSWORD=$env:DB_PASSWORD
$env:SPRING_FLYWAY_URL=$env:SPRING_DATASOURCE_URL
$env:SPRING_FLYWAY_USER=$env:DB_USERNAME
$env:SPRING_FLYWAY_PASSWORD=$env:DB_PASSWORD
$env:SERVER_ADDRESS='127.0.0.1'
$env:FINCORE_LOCAL_MAILBOX=Join-Path $env:LOCALAPPDATA 'FinCorePreview\mail'
New-Item -Path $env:FINCORE_LOCAL_MAILBOX -ItemType Directory -Force | Out-Null
$bytes=New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$env:JWT_SECRET=[Convert]::ToBase64String($bytes)
Write-Host "Preview only. Codes appear in $env:FINCORE_LOCAL_MAILBOX"
Write-Host "After both servers start open http://localhost:3000"
.\mvnw.cmd spring-boot:run
