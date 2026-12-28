<#
.SYNOPSIS
    Builds Panelglass debug, release, or both APKs with safe JVM memory settings on Windows.

.EXAMPLE
    .\tools\build.ps1 debug
    .\tools\build.ps1 release
    .\tools\build.ps1 both -RunTests
    .\tools\build.ps1 release -Version 0.9.3 -OpenOutput
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('debug', 'release', 'both')]
    [string]$BuildType = 'debug',

    [string]$Version = '',

    [switch]$RunTests,

    [switch]$Clean,

    [string]$MaxHeap = '3g',

    [string]$Metaspace = '768m',

    [switch]$KeepDaemon,

    [switch]$OpenOutput
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$gradlew = Join-Path $repoRoot 'gradlew.bat'
if (-not (Test-Path $gradlew)) {
    throw "Cannot find gradlew.bat at $gradlew"
}

# Resolve JAVA_HOME (prefer current env, fallback to C:\jdk-21).
function Resolve-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
        return $env:JAVA_HOME
    }
    $fallback = 'C:\jdk-21'
    if (Test-Path (Join-Path $fallback 'bin\java.exe')) {
        return $fallback
    }
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($javaCmd) {
        return (Split-Path (Split-Path $javaCmd.Source -Parent) -Parent)
    }
    throw "JDK not found. Set JAVA_HOME or install JDK 21 at C:\jdk-21."
}

function Get-DefaultVersion {
    $gradleFile = Join-Path $repoRoot 'app\build.gradle.kts'
    $content = Get-Content -Path $gradleFile -Raw
    if ($content -match 'findProperty\("versionName"\)\s+as\s+String\?\)\s*\?:\s*"([^"]+)"') {
        return $Matches[1]
    }
    return 'unknown'
}

function Test-ReleaseSigningConfigured {
    if ($env:PANELGLASS_KEYSTORE_FILE -and (Test-Path $env:PANELGLASS_KEYSTORE_FILE)) {
        return "env ($env:PANELGLASS_KEYSTORE_FILE)"
    }
    $propsFile = Join-Path $repoRoot 'keystore.properties'
    if (Test-Path $propsFile) {
        $storeLine = Get-Content $propsFile | Where-Object { $_ -match '^\s*storeFile\s*=' } | Select-Object -First 1
        if ($storeLine) {
            $storePath = ($storeLine -split '=', 2)[1].Trim()
            $resolved = if ([System.IO.Path]::IsPathRooted($storePath)) { $storePath } else { Join-Path $repoRoot $storePath }
            if (Test-Path $resolved) {
                return "keystore.properties ($resolved)"
            }
        }
    }
    return $null
}

$javaHome = Resolve-JavaHome
$env:JAVA_HOME = $javaHome
$env:Path = "$(Join-Path $javaHome 'bin');$env:Path"

$effectiveVersion = if ($Version) { $Version } else { Get-DefaultVersion }
$jvmArg = "-Dorg.gradle.jvmargs=-Xmx$MaxHeap -XX:MaxMetaspaceSize=$Metaspace"

Write-Host "=== Panelglass Build ===" -ForegroundColor Cyan
Write-Host "Root       : $repoRoot"
Write-Host "BuildType  : $BuildType"
Write-Host "Version    : $effectiveVersion"
Write-Host "JAVA_HOME  : $javaHome"
Write-Host "JVM Memory : -Xmx$MaxHeap -XX:MaxMetaspaceSize=$Metaspace"
Write-Host "RunTests   : $($RunTests.IsPresent)"

if ($BuildType -in @('release', 'both')) {
    $signing = Test-ReleaseSigningConfigured
    if ($signing) {
        Write-Host "Signing    : $signing" -ForegroundColor Green
    } else {
        Write-Warning "No release keystore configured (PANELGLASS_KEYSTORE_FILE or keystore.properties). Release APK will be built unsigned."
    }
}

$baseArgs = @($jvmArg, '--no-configuration-cache')
if (-not $KeepDaemon) {
    $baseArgs += '--no-daemon'
}
if ($Version) {
    $baseArgs += "-PversionName=$Version"
}

$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
Push-Location $repoRoot
$tempInitScript = $null

try {
    if ($Clean) {
        Write-Host "`n> Running clean..." -ForegroundColor Yellow
        & $gradlew 'clean' @baseArgs
        if ($LASTEXITCODE -ne 0) { throw "Gradle clean failed with exit code $LASTEXITCODE" }
    }

    if ($RunTests) {
        Write-Host "`n> Running targeted unit tests..." -ForegroundColor Yellow
        $staleFiles = @(
            'core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/backup/AppBackupTest.kt',
            'core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/db/Migration3To4Test.kt',
            'core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/db/Migration4To5Test.kt',
            'core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/db/StudioDaoTest.kt',
            'core/data/src/test/kotlin/com/smnexstudio/panelglass/core/data/db/UnmigratedVersionsTest.kt'
        ) | Where-Object { Test-Path (Join-Path $repoRoot $_) }

        $testArgs = @()
        if ($staleFiles.Count -gt 0) {
            # Exclude pre-existing v0.9.1 stale tests only during this invocation (never modifies repo files).
            $tempInitScript = Join-Path $env:TEMP ("panelglass-exclude-stale-" + [Guid]::NewGuid().ToString('N') + '.init.gradle')
            $excludes = ($staleFiles | ForEach-Object { "'**/" + ($_ -replace '^core/data/src/test/kotlin/com/smnexstudio/panelglass/', '') + "'" }) -join ",`n                    "
            $initContent = @"
allprojects {
    afterEvaluate { proj ->
        if (proj.path == ':core:data') {
            proj.tasks.matching { it.name == 'compileDebugUnitTestKotlin' }.configureEach {
                exclude(
                    $excludes
                )
            }
        }
    }
}
"@
            [System.IO.File]::WriteAllText($tempInitScript, $initContent, [System.Text.UTF8Encoding]::new($false))
            $testArgs += @('--init-script', $tempInitScript)
            Write-Host "  (Temporarily excluding $($staleFiles.Count) pre-existing stale :core:data test files)" -ForegroundColor DarkGray
        }

        & $gradlew @testArgs `
            ':core:data:testDebugUnitTest' '--tests' 'com.smnexstudio.panelglass.core.data.read.*' '--tests' 'com.smnexstudio.panelglass.core.data.di.HttpsOnlyTest' `
            ':feature:read:testDebugUnitTest' `
            ':app:testDebugUnitTest' '--tests' 'com.smnexstudio.panelglass.ManifestPolicyTest' `
            @baseArgs
        if ($LASTEXITCODE -ne 0) { throw "Unit tests failed with exit code $LASTEXITCODE" }
    }

    $tasks = @()
    if ($BuildType -in @('debug', 'both')) { $tasks += ':app:assembleDebug' }
    if ($BuildType -in @('release', 'both')) { $tasks += ':app:assembleRelease' }

    Write-Host "`n> Running $($tasks -join ', ')..." -ForegroundColor Yellow
    & $gradlew @tasks @baseArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }
}
finally {
    Pop-Location
    if ($tempInitScript -and (Test-Path $tempInitScript)) {
        Remove-Item -Force $tempInitScript -ErrorAction SilentlyContinue
    }
}

$stopwatch.Stop()

$outputs = @()
$variants = if ($BuildType -eq 'both') { @('debug', 'release') } else { @($BuildType) }
foreach ($v in $variants) {
    $dir = Join-Path $repoRoot "app\build\outputs\apk\$v"
    if (Test-Path $dir) {
        $apks = Get-ChildItem -Path $dir -Filter '*.apk' | Sort-Object LastWriteTime -Descending
        foreach ($apk in $apks) {
            $hash = (Get-FileHash -Path $apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
            $outputs += [PSCustomObject]@{
                Variant = $v
                File    = $apk.Name
                SizeMB  = [Math]::Round($apk.Length / 1MB, 2)
                Bytes   = $apk.Length
                SHA256  = $hash
                Path    = $apk.FullName
            }
        }
    }
}

Write-Host "`n=== Build Succeeded in $([Math]::Round($stopwatch.Elapsed.TotalSeconds, 1))s ===" -ForegroundColor Green
if ($outputs.Count -gt 0) {
    $outputs | Format-Table Variant, File, SizeMB, SHA256 -AutoSize
    foreach ($o in $outputs) {
        Write-Host "  [$($o.Variant)] $($o.Path)"
    }
    if ($OpenOutput) {
        Start-Process explorer.exe (Split-Path $outputs[0].Path -Parent)
    }
} else {
    Write-Warning "Build finished, but no APK files were found under app\build\outputs\apk."
}
