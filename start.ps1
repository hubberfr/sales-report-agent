param([switch]$DatabaseOnly)
$ErrorActionPreference = 'Stop'
Push-Location -LiteralPath $PSScriptRoot
try {
    if (-not (Test-Path -LiteralPath '.env')) {
        $random = [Security.Cryptography.RandomNumberGenerator]::Create()
        try {
            $settings = foreach ($key in 'DB_ROOT_PASSWORD', 'DB_APP_PASSWORD', 'DB_READER_PASSWORD') {
                $bytes = [byte[]]::new(24)
                $random.GetBytes($bytes)
                $key + '=' + [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
            }
            $settings += 'DB_PORT=3307'
            $settings += 'APP_PORT=8080'
            $settings | Set-Content -LiteralPath '.env' -Encoding Ascii
        } finally {
            $random.Dispose()
        }
    }
    if ($DatabaseOnly) {
        docker compose up -d --wait mysql
    } else {
        & .\mvnw.cmd -B -ntp package
        if ($LASTEXITCODE -ne 0) { throw 'Maven package failed. Check the build output.' }
        docker compose up -d --build --wait
    }
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed. Check docker compose ps.' }
    docker compose ps
} finally {
    Pop-Location
}
