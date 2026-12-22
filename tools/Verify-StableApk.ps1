param(
    [Parameter(Mandatory)][string]$Apk,
    [string]$SdkRoot = $env:ANDROID_HOME,
    [string]$VersionName = '4.1',
    [int]$VersionCode = 48
)
$ErrorActionPreference = 'Stop'
$apkFile = (Resolve-Path -LiteralPath $Apk).Path
if (!$SdkRoot) { throw 'Set ANDROID_HOME or pass -SdkRoot.' }
$buildTools = Get-ChildItem -LiteralPath (Join-Path $SdkRoot 'build-tools') -Directory |
    Where-Object { (Test-Path -LiteralPath (Join-Path $_.FullName 'apksigner.bat')) -and
        (Test-Path -LiteralPath (Join-Path $_.FullName 'aapt.exe')) } |
    Sort-Object { [version]($_.Name -replace '-.*$', '') } -Descending | Select-Object -First 1
if (!$buildTools) { throw 'Android aapt and apksigner tools were not found.' }
$badging = & (Join-Path $buildTools.FullName 'aapt.exe') dump badging $apkFile 2>&1
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect the APK.' }
$packageLine = $badging | Where-Object { "$_" -like 'package:*' } | Select-Object -First 1
if ("$packageLine" -notmatch "name='com\.droidlink\.app\.stable'" -or
    "$packageLine" -notmatch "versionCode='$VersionCode'" -or
    "$packageLine" -notmatch ("versionName='" + [regex]::Escape($VersionName) + "'")) {
    throw 'APK package or version does not match the stable update.'
}
if ($badging -match 'application-debuggable') { throw 'A stable update must not be debuggable.' }
$manifest = & (Join-Path $buildTools.FullName 'aapt.exe') dump xmltree $apkFile AndroidManifest.xml 2>&1
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect the APK manifest.' }
if ($manifest -match 'RenderProbeActivity|CaptureProbeActivity') { throw 'Debug probe activities must not ship.' }
$signature = & (Join-Path $buildTools.FullName 'apksigner.bat') verify --print-certs $apkFile 2>&1
if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
$expected = 'f1bf8d9b8fe6aec751e98d0f49dc697d12acb5edd464e56d9a1b47d95818f94a'
$certificates = @($signature | ForEach-Object {
    if ("$_" -match 'certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$') { $Matches[1].ToLowerInvariant() }
} | Select-Object -Unique)
if ($certificates.Count -ne 1 -or $certificates[0] -ne $expected) {
    throw 'The certificate does not match published 4.0 Stable. Do not publish or install this APK.'
}
[pscustomobject]@{
    Package = 'com.droidlink.app.stable'
    VersionName = $VersionName
    VersionCode = $VersionCode
    CertificateSHA256 = $expected
    ApkSHA256 = (Get-FileHash -LiteralPath $apkFile -Algorithm SHA256).Hash.ToLowerInvariant()
}
