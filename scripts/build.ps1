$ErrorActionPreference='Stop'
$base=Split-Path -Parent $PSScriptRoot
Push-Location (Join-Path $base 'frontend')
try {npm ci;if($LASTEXITCODE -ne 0){throw 'npm ci failed'};npm run build;if($LASTEXITCODE -ne 0){throw 'frontend build failed'}}finally{Pop-Location}
$static=Join-Path $base 'backend\src\main\resources\static'
New-Item -ItemType Directory -Force $static | Out-Null
Copy-Item (Join-Path $base 'frontend\dist\*') $static -Recurse -Force
Push-Location (Join-Path $base 'backend')
try {mvn package -DskipTests;if($LASTEXITCODE -ne 0){throw 'backend build failed'}}finally{Pop-Location}
Write-Host 'Built backend/target/trace-mes-1.0.0.jar. Integration tests require TEST_DB_URL and run separately with mvn test.'
