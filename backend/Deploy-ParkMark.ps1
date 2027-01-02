param(
    [ValidateSet("mock","gemini","disabled")]
    [string]$Mode = "mock",
    [switch]$SyntheticImagesOnly,
    [string]$AccountId = "",
    [string]$BackendUrl = "https://parkmark-ai.parkmark.workers.dev"
)
$ErrorActionPreference = "Stop"
if ($Mode -eq "gemini" -and !$SyntheticImagesOnly) {
    throw "Gemini testing requires -SyntheticImagesOnly. Do not upload personal photos on the free API."
}
if ($BackendUrl -notmatch '^https://parkmark-ai\.[a-z0-9-]+\.workers\.dev$') { throw "Unexpected Worker URL." }
if ($AccountId -and $AccountId -notmatch '^[a-fA-F0-9]{32}$') { throw "Invalid Cloudflare account ID." }
$root = Split-Path -Parent $PSScriptRoot
$google = Get-Content -LiteralPath (Join-Path $root "app\google-services.json") -Raw -Encoding UTF8 | ConvertFrom-Json
$client = @($google.client | Where-Object { $_.client_info.android_client_info.package_name -eq "com.rangosch.koamark" })
if ($client.Count -ne 1) { throw "Expected exactly one KoaMark Android client." }
$id = [string]$google.project_info.project_id
$number = [string]$google.project_info.project_number
$app = [string]$client[0].client_info.mobilesdk_app_id
if ($id -notmatch '^[a-z0-9-]+$' -or $number -notmatch '^\d+$' -or $app -notmatch "^1:${number}:android:[a-f0-9]+$") { throw "Invalid Firebase metadata." }
$config = Get-Content -LiteralPath (Join-Path $PSScriptRoot "wrangler.jsonc") -Raw -Encoding UTF8 | ConvertFrom-Json
$config.vars.FIREBASE_PROJECT_ID = $id
$config.vars.FIREBASE_PROJECT_NUMBER = $number
$config.vars.FIREBASE_APP_ID = $app
$config.vars.AI_MODE = $Mode
$config.vars | Add-Member -NotePropertyName "NONPERSONAL_TESTS_ONLY" -NotePropertyValue $(if ($Mode -eq "gemini") { "confirmed" } else { "not-confirmed" })
if ($AccountId) { $config | Add-Member -NotePropertyName "account_id" -NotePropertyValue $AccountId }
$required = @()
if ($Mode -ne "disabled") { $required += "TESTER_UIDS" }
if ($Mode -eq "gemini") { $required += "GEMINI_API_KEY" }
if ($required.Count -gt 0) {
    $config | Add-Member -NotePropertyName "secrets" -NotePropertyValue @{ required = @($required) }
}
# The local config contains only public IDs and non-secret settings; it is gitignored.
$local = Join-Path $PSScriptRoot "wrangler.local.json"
$utf8 = [System.Text.UTF8Encoding]::new($false)
[IO.File]::WriteAllText($local, ($config | ConvertTo-Json -Depth 16), $utf8)
Push-Location $PSScriptRoot
try {
    & npm.cmd ci --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw "npm install failed." }
    & npm.cmd test
    if ($LASTEXITCODE -ne 0) { throw "Tests failed. No deployment made." }
    $wrangler = Join-Path $PSScriptRoot "node_modules\.bin\wrangler.cmd"
    # Require an existing Worker and existing secrets; never create a new Worker
    # or overwrite the tester allowlist. Wrangler's secret list only returns names.
    & $wrangler deployments list --config $local
    if ($LASTEXITCODE -ne 0) { throw "Existing Worker not accessible. Run wrangler login in this terminal if needed." }
    if ($Mode -ne "disabled") {
        $secrets = (& $wrangler secret list --config $local --format json | Out-String)
        if ($LASTEXITCODE -ne 0) { throw "Could not verify existing Worker secrets." }
        $names = @($secrets | ConvertFrom-Json | ForEach-Object { $_.name })
        foreach ($name in $required) {
            if ($names -notcontains $name) { throw "Missing Worker secret: $name. Set it using wrangler secret put $name --config wrangler.local.json." }
        }
    }
    & $wrangler deploy --config $local --keep-vars
    if ($LASTEXITCODE -ne 0) { throw "Deployment failed." }
    $health = $null
    for ($attempt = 1; $attempt -le 5; $attempt++) {
        try {
            $raw = & curl.exe --fail --silent --show-error --max-time 15 "$BackendUrl/health"
            if ($LASTEXITCODE -eq 0) { $health = $raw | ConvertFrom-Json }
            if ($health.revision -eq "isolated-gemini-test-tiers-v7") { break }
        } catch { }
        Start-Sleep -Seconds 3
    }
    if (!$health -or $health.revision -ne "isolated-gemini-test-tiers-v7") { throw "Deployed, but could not verify the new revision at $BackendUrl/health. Check Wrangler output." }
    Write-Host "Verified Worker revision: $($health.revision). Requested mode: $Mode. No Android rebuild needed."
} finally {
    Pop-Location
}
