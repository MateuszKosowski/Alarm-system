#Requires -Version 5.0
<#
.SYNOPSIS
Generates fresh Pushy data JSON for one remote Android test. Does not send anything.
.DESCRIPTION
Reads only the two public payload limits from the repository's .env file.
Never reads an API key, performs a network request, or modifies configuration.
.EXAMPLE
.\scripts\New-PushTestPayload.ps1 -CopyToClipboard
.EXAMPLE
.\scripts\New-PushTestPayload.ps1 -Message 'Remote notification test' -TtlSeconds 90
#>
[CmdletBinding()]
param(
    [string]$Message = 'Alarm testowy - to tylko proba.',
    [long]$TtlSeconds = 120,
    [switch]$CopyToClipboard
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Get-PublicPushSettings {
    $settings = @{
        PUSH_TEST_MAX_TTL_SECONDS = '300'
        PUSH_TEST_MAX_MESSAGE_LENGTH = '240'
    }
    $repositoryPath = Split-Path -Parent $PSScriptRoot
    $configurationPath = Join-Path $repositoryPath '.env'
    if (Test-Path -LiteralPath $configurationPath -PathType Leaf) {
        $seen = @{}
        foreach ($line in [System.IO.File]::ReadLines($configurationPath)) {
            # Do not execute, import, export, or print the contents of .env.
            # All unrelated entries, including credentials, are ignored.
            $entry = [regex]::Match($line,
                '^\s*(PUSH_TEST_MAX_TTL_SECONDS|PUSH_TEST_MAX_MESSAGE_LENGTH)\s*=\s*(.*?)\s*$')
            if (-not $entry.Success) {
                continue
            }
            $name = $entry.Groups[1].Value
            if ($seen.ContainsKey($name)) {
                throw 'Duplicate public Pushy setting in .env.'
            }
            $seen[$name] = $true
            $value = $entry.Groups[2].Value.Trim()
            if ($value.Length -ge 2 -and
                    (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                    ($value.StartsWith("'") -and $value.EndsWith("'")))) {
                $value = $value.Substring(1, $value.Length - 2)
            }
            $settings[$name] = $value
        }
    }
    return $settings
}

function ConvertTo-PublicPositiveInteger {
    param([string]$Value, [long]$Maximum)

    [long]$parsed = 0
    if (-not [long]::TryParse($Value, [System.Globalization.NumberStyles]::None,
            [System.Globalization.CultureInfo]::InvariantCulture, [ref]$parsed) -or
            $parsed -lt 1 -or $parsed -gt $Maximum) {
        throw 'Invalid public Pushy limit in .env.'
    }
    return $parsed
}

function ConvertTo-TestMessage {
    param([string]$Value, [long]$MaximumCodePoints)

    # Validate the original text before trimming, so even a leading newline is rejected.
    for ($index = 0; $index -lt $Value.Length; $index++) {
        $character = $Value[$index]
        if ([char]::IsControl($character)) {
            throw 'The test message must not contain control characters.'
        }
        if ([char]::IsHighSurrogate($character)) {
            if ($index + 1 -ge $Value.Length -or
                    -not [char]::IsLowSurrogate($Value[$index + 1])) {
                throw 'The test message contains invalid Unicode.'
            }
            $index++
        } elseif ([char]::IsLowSurrogate($character)) {
            throw 'The test message contains invalid Unicode.'
        }
    }

    $normalized = $Value.Trim()
    [long]$codePoints = 0
    for ($index = 0; $index -lt $normalized.Length; $index++) {
        $codePoints++
        if ([char]::IsHighSurrogate($normalized[$index])) {
            $index++
        }
    }
    if ($codePoints -lt 1 -or $codePoints -gt $MaximumCodePoints) {
        throw 'The test message is empty or exceeds the configured Unicode character limit.'
    }
    return $normalized
}

$publicSettings = Get-PublicPushSettings
$maximumTtl = ConvertTo-PublicPositiveInteger -Value $publicSettings.PUSH_TEST_MAX_TTL_SECONDS `
    -Maximum 3600
$maximumMessageLength = ConvertTo-PublicPositiveInteger `
    -Value $publicSettings.PUSH_TEST_MAX_MESSAGE_LENGTH -Maximum 1000
if ($TtlSeconds -lt 1 -or $TtlSeconds -gt $maximumTtl) {
    throw 'TtlSeconds must be positive and must not exceed PUSH_TEST_MAX_TTL_SECONDS.'
}
$normalizedMessage = ConvertTo-TestMessage -Value $Message -MaximumCodePoints $maximumMessageLength
[long]$issuedAt = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
[long]$expiresAt = $issuedAt + $TtlSeconds
$payload = [ordered]@{
    type = 'alarm_test'
    event_id = [Guid]::NewGuid().ToString('D').ToLowerInvariant()
    issued_at = $issuedAt
    expires_at = $expiresAt
    message = $normalizedMessage
}
$json = $payload | ConvertTo-Json -Depth 3

if ($CopyToClipboard) {
    if (-not (Get-Command Set-Clipboard -ErrorAction SilentlyContinue)) {
        throw 'Set-Clipboard is unavailable. Run without -CopyToClipboard and copy the JSON manually.'
    }
    Set-Clipboard -Value $json -ErrorAction Stop
}

# Only the non-secret test payload is emitted; it contains no token or API key.
$json
