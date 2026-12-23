param([string]$Command = 'stats')
$demoArguments = $args
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $build = 'server/target'
    if ($Command -eq 'seed') {
        & mvn -B -ntp -pl server -am -Pdeploy-dist package
        if ($LASTEXITCODE -ne 0) { throw 'Maven build failed; chua seed database.' }
    }
    if (!(Test-Path "$build/server-1.0-SNAPSHOT.jar")) { throw 'Chay mvn -pl server -am -Pdeploy-dist package truoc.' }
    & java -cp "$build/server-1.0-SNAPSHOT.jar;$build/lib/*" com.studyconnect.server.demo.DemoCli $Command @demoArguments
    if ($LASTEXITCODE -ne 0) { throw "Demo command failed: $LASTEXITCODE" }
} finally { Pop-Location }
