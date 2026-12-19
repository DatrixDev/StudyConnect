param(
    [string]$ServerHost = 'localhost',
    [ValidateRange(1, 65535)][int]$TcpPort = 2006,
    [ValidateRange(1, 65535)][int]$FilePort = 2007,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (-not $SkipBuild) {
        & mvn -Pisolated-build -pl client -am package
        if ($LASTEXITCODE -ne 0) { throw 'Client build failed. No application was launched.' }
    }

    $clientJar = Join-Path $PSScriptRoot '.verification-build/client/client-1.0-SNAPSHOT-jar-with-dependencies.jar'
    if (-not (Test-Path -LiteralPath $clientJar -PathType Leaf)) {
        throw 'Packaged Client is missing. Run .\run-client.ps1 without -SkipBuild first.'
    }

    # A running JVM keeps its own immutable JAR even when the IDE/Maven rebuilds elsewhere.
    $clientHash = (Get-FileHash -LiteralPath $clientJar -Algorithm SHA256).Hash
    $runtimeDirectory = Join-Path $PSScriptRoot ('.runtime/client/' + $clientHash)
    $runtimeJar = Join-Path $runtimeDirectory 'client.jar'
    New-Item -ItemType Directory -Path $runtimeDirectory -Force | Out-Null
    if (-not (Test-Path -LiteralPath $runtimeJar)) {
        Copy-Item -LiteralPath $clientJar -Destination $runtimeJar
    }
    if ((Get-FileHash -LiteralPath $runtimeJar -Algorithm SHA256).Hash -ne $clientHash) {
        throw 'Runtime JAR checksum does not match the build. No application was launched.'
    }

    & java -jar $runtimeJar $ServerHost $TcpPort $FilePort
    if ($LASTEXITCODE -ne 0) { throw "Client exited with code $LASTEXITCODE" }
} finally {
    Pop-Location
}
