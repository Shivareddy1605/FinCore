param([Parameter(Mandatory=$true)][ValidateSet('OPERATIONS','ADMIN')][string]$Role)
$ErrorActionPreference='Stop'
$psql = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\psql.exe'
if (!(Test-Path $psql)) { $psql=(Get-Command psql.exe).Source }
$email = $Role.ToLower()+'-'+[guid]::NewGuid().ToString('N')+'@example.com'
$bytes=New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$password=[Convert]::ToBase64String($bytes)
$body=@{email=$email;password=$password}|ConvertTo-Json
$created=Invoke-RestMethod -Uri http://127.0.0.1:8080/api/auth/register -Method Post -ContentType application/json -Body $body
$id=([guid]$created.id).ToString()
$result = & $psql -X -W -At -h localhost -U postgres -d fincore_preview -c "UPDATE user_accounts SET role='$Role' WHERE id='$id' AND email='$email' AND status='ACTIVE' AND role='BORROWER' AND customer_id IS NULL RETURNING email"
if ($LASTEXITCODE -ne 0 -or $result -notcontains $email) {throw 'No staff account was promoted. Check the preview server.'}
Write-Host "$Role account for local preview only"
Write-Host $email
Write-Host $password
