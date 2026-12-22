# Starts the Skydive server on this computer. Close the window to stop it.
$ErrorActionPreference = "Stop"
chcp 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

# New files wait in "update" and go in at the next start. The old ones are kept in a backup folder.
$update = Join-Path $PSScriptRoot "update"
if (Test-Path (Join-Path $update "*.jar")) {
    $lib = Join-Path $PSScriptRoot "lib"
    $backup = Join-Path $PSScriptRoot ("lib-backup-" + (Get-Date -Format "yyyyMMdd-HHmmss"))
    New-Item -ItemType Directory -Path $backup | Out-Null
    $files = Get-ChildItem -Path $update -Filter "*.jar"
    foreach ($file in $files) {
        $old = Join-Path $lib $file.Name
        if (Test-Path $old) { Copy-Item -Path $old -Destination $backup }
    }
    foreach ($file in $files) { Move-Item -Path $file.FullName -Destination $lib -Force }
    Write-Host "Updated the server."
}

if (-not $env:JAVA_HOME) {
    $studio = Join-Path $env:ProgramFiles "Android\Android Studio\jbr"
    if (Test-Path $studio) { $env:JAVA_HOME = $studio }
}
function Read-Key($question) {
    $secret = Read-Host $question -AsSecureString
    return [System.Net.NetworkCredential]::new("", $secret).Password.Trim()
}

# Another service's address and model name are kept in this file. Keys are never written to disk.
$other = Join-Path $PSScriptRoot "other-ai.txt"
if (-not $env:ANTHROPIC_API_KEY -and -not $env:GEMINI_API_KEY -and -not $env:SKYDIVE_API_KEY) {
    if (-not (Test-Path $other)) {
        $key = Read-Key "Paste your Gemini or Claude API key, or press Enter to use another service"
        if ($key.StartsWith("sk-ant-")) { $env:ANTHROPIC_API_KEY = $key }
        elseif ($key) { $env:GEMINI_API_KEY = $key }
        else {
            $address = (Read-Host "The service's API address, for example https://api.deepseek.com").Trim()
            $name = (Read-Host "The model's name, exactly as the service writes it").Trim()
            if (-not $address -or -not $name) { throw "Both the address and the model name are needed." }
            Set-Content -Path $other -Value $address, $name -Encoding UTF8
        }
    }
    if (Test-Path $other) {
        $env:SKYDIVE_API_URL, $env:SKYDIVE_MODEL = Get-Content -Path $other -Encoding UTF8
        Write-Host "Using $env:SKYDIVE_MODEL. To choose again, delete other-ai.txt in this folder."
        $env:SKYDIVE_API_KEY = Read-Key "Paste that service's API key"
    }
}
if (-not $env:SKYDIVE_DATA) { $env:SKYDIVE_DATA = Join-Path $PSScriptRoot "skydive-data" }
Write-Host "If Windows asks about the firewall, allow private networks, so your phone can connect."
& (Join-Path $PSScriptRoot "bin\proxy.bat")
