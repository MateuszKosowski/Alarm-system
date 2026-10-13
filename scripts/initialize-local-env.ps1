$ErrorActionPreference = 'Stop'
$workspacePath = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$envPath = Join-Path $workspacePath '.env'
$encoding = [System.Text.UTF8Encoding]::new($false)

function New-Secret([int] $length) {
    $secretBytes = [byte[]]::new($length)
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($secretBytes) } finally { $generator.Dispose() }
    return [Convert]::ToBase64String($secretBytes)
}

if (-not (Test-Path -LiteralPath $envPath)) {
    $envText = [System.IO.File]::ReadAllText((Join-Path $workspacePath '.env.example'))
    $envText = $envText.Replace('POSTGRES_PASSWORD=change-me-local', 'POSTGRES_PASSWORD=' + (New-Secret 24))
    $envText = $envText.Replace('APP_PASSWORD=change-me-local', 'APP_PASSWORD=' + (New-Secret 24))
} else {
    $envText = [System.IO.File]::ReadAllText($envPath)
}

$keyMatch = [regex]::Match($envText, '(?m)^ADMIN_MFA_ENCRYPTION_KEY=([^\r\n]*)')
if ($keyMatch.Success -and -not [string]::IsNullOrWhiteSpace($keyMatch.Groups[1].Value)) {
    try { $keyBytes = [Convert]::FromBase64String($keyMatch.Groups[1].Value.Trim()) } catch { throw 'ADMIN_MFA_ENCRYPTION_KEY must be a Base64-encoded 32-byte key.' }
    if ($keyBytes.Length -ne 32) { throw 'ADMIN_MFA_ENCRYPTION_KEY must be a Base64-encoded 32-byte key.' }
} elseif ($keyMatch.Success) {
    $envText = $envText.Remove($keyMatch.Index, $keyMatch.Length).Insert($keyMatch.Index, 'ADMIN_MFA_ENCRYPTION_KEY=' + (New-Secret 32))
} else {
    if (-not $envText.EndsWith("`n")) { $envText += "`r`n" }
    $envText += 'ADMIN_MFA_ENCRYPTION_KEY=' + (New-Secret 32) + "`r`n"
}

$templateText = [System.IO.File]::ReadAllText((Join-Path $workspacePath '.env.example'))
$lineEnding = if ($envText.Contains("`r`n")) { "`r`n" } else { "`n" }
$missingDefaults = [System.Collections.Generic.List[string]]::new()
foreach ($setting in [regex]::Matches($templateText, '(?m)^([A-Z][A-Z0-9_]*)=([^\r\n]*)')) {
    $settingName = $setting.Groups[1].Value
    if ([regex]::IsMatch($envText, '(?m)^[ \t]*' + [regex]::Escape($settingName) + '=')) {
        continue
    }
    $settingValue = $setting.Groups[2].Value
    if ($settingName -in @('POSTGRES_PASSWORD', 'APP_PASSWORD')) {
        $settingValue = New-Secret 24
    }
    $missingDefaults.Add($settingName + '=' + $settingValue)
}
if ($missingDefaults.Count -gt 0) {
    if (-not $envText.EndsWith("`n")) { $envText += $lineEnding }
    $envText += $lineEnding + '# Missing defaults copied from .env.example; existing settings were preserved.' + $lineEnding
    $envText += ($missingDefaults -join $lineEnding) + $lineEnding
}

[System.IO.File]::WriteAllText($envPath, $envText, $encoding)
Write-Output 'Local environment configured. Existing passwords and MFA encryption key were preserved.'
