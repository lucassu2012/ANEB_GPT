$ErrorActionPreference = 'Stop'
$sdk = Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
if (!(Test-Path -LiteralPath $sdk)) { throw 'Set ANDROID_HOME to an SDK containing platforms/android-35/android.jar' }
$out = (New-Item -ItemType Directory -Path ([IO.Path]::Combine([IO.Path]::GetTempPath(),[guid]::NewGuid().ToString()))).FullName
Push-Location $PSScriptRoot
try {
    & javac -encoding UTF-8 --release 8 -cp $sdk -d $out src/aneb/livepanel/DeviceRate.java android/aneb/livepanel/AndroidDeviceRate.java test/aneb/livepanel/DeviceRateTest.java ../live-player-probe/src/com/aneb/lab/liveplayer/ProbeTraffic.java
    if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
    & java -cp $out aneb.livepanel.DeviceRateTest
    if ($LASTEXITCODE -ne 0) { throw "test failed: $LASTEXITCODE" }
    "Compiled classes: $out"
} finally { Pop-Location }
