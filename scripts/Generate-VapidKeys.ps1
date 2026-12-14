$ErrorActionPreference = 'Stop'

$vapidDirectory = Join-Path $env:USERPROFILE '.task-api'
$vapidFile = Join-Path $vapidDirectory 'vapid.properties'

if (Test-Path -LiteralPath $vapidFile) {
  throw "VAPID key file already exists at $vapidFile. Keep the current keys, or remove the file only if you intend to replace them and resubscribe your devices."
}

New-Item -ItemType Directory -Path $vapidDirectory -Force | Out-Null
$keyGenerator = [System.Security.Cryptography.ECDsa]::Create(
  [System.Security.Cryptography.ECCurve]::CreateFromFriendlyName('nistP256')
)

try {
  $parameters = $keyGenerator.ExportParameters($true)
  $publicPoint = [byte[]]::new(65)
  $publicPoint[0] = 4
  [Array]::Copy($parameters.Q.X, 0, $publicPoint, 1, 32)
  [Array]::Copy($parameters.Q.Y, 0, $publicPoint, 33, 32)

  $base64Url = {
    param([byte[]]$bytes)
    [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
  }

  $publicKey = & $base64Url $publicPoint
  $privateKey = & $base64Url $parameters.D
  $lines = @(
    "VAPID_PUBLIC_KEY=$publicKey",
    "VAPID_PRIVATE_KEY=$privateKey",
    'VAPID_SUBJECT=mailto:admin@keepmoving88.asia'
  )
  [System.IO.File]::WriteAllLines($vapidFile, $lines, [System.Text.UTF8Encoding]::new($false))
  Write-Output "VAPID keys saved to $vapidFile. Keep this file private; the keys are not printed."
}
finally {
  if ($null -ne $keyGenerator) {
    $keyGenerator.Dispose()
  }
}
