# Starts the Skydive server on this computer. Close the window to stop it.
$ErrorActionPreference = "Stop"
chcp 65001 | Out-Null
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

if (-not $env:JAVA_HOME) {
    $studio = Join-Path $env:ProgramFiles "Android\Android Studio\jbr"
    if (Test-Path $studio) { $env:JAVA_HOME = $studio }
}
if (-not $env:ANTHROPIC_API_KEY -and -not $env:GEMINI_API_KEY) {
    # Kept in this window only. Nothing is written to disk.
    $secret = Read-Host "Paste your Gemini or Claude API key" -AsSecureString
    $key = [System.Net.NetworkCredential]::new("", $secret).Password.Trim()
    if ($key.StartsWith("sk-ant-")) { $env:ANTHROPIC_API_KEY = $key } else { $env:GEMINI_API_KEY = $key }
}
if (-not $env:SKYDIVE_DATA) { $env:SKYDIVE_DATA = Join-Path $PSScriptRoot "skydive-data" }
Write-Host "If Windows asks about the firewall, allow private networks, so your phone can connect."
& (Join-Path $PSScriptRoot "bin\proxy.bat")
