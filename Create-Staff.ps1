param([Parameter(Mandatory=$true)][ValidateSet('OPERATIONS','ADMIN')][string]$Role)
$ErrorActionPreference='Stop'
$psql = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\psql.exe'
if (!(Test-Path $psql)) { $psql=(Get-Command psql.exe).Source }
$email = (Read-Host 'Enter the verified email of your new staff-only preview account').Trim().ToLowerInvariant()
if ($email -notmatch '^[a-z0-9._+-]+@[a-z0-9.-]+$') {throw 'Invalid test email'}
$result = & $psql -X -W -At -h localhost -U postgres -d fincore_preview -c "UPDATE user_accounts SET role='$Role',token_version=token_version+1 WHERE email='$email' AND status='ACTIVE' AND role='BORROWER' AND customer_id IS NULL AND verified_mobile IS NOT NULL AND EXISTS (SELECT 1 FROM account_preferences WHERE user_id=user_accounts.id AND verified_at IS NOT NULL) RETURNING email"
if ($LASTEXITCODE -ne 0 -or $result -notcontains $email) {throw 'No staff account promoted. Use a newly verified account without a borrower profile.'}
Write-Host "Sign in again as $Role"
