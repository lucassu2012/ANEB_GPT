param([Parameter(Mandatory=$true)][string]$EvidenceRoot,
      [ValidatePattern('^cleanup(?:-[a-z0-9-]+)?\.json$')][string]$ReceiptFile='cleanup.json')
$ErrorActionPreference = 'Stop'
$evidence = (Resolve-Path -LiteralPath $EvidenceRoot).Path
if ((Split-Path -Leaf $evidence) -ne 'DouyinFixedPlayer') { throw 'Not the qualification evidence folder' }
$receipt = Join-Path $evidence $ReceiptFile
if (Test-Path -LiteralPath $receipt) { throw 'Will not overwrite an existing receipt' }
$own = (Resolve-Path -LiteralPath (Join-Path $env:TEMP 'aneb-official-player-qual-v1')).Path
$avds = (Resolve-Path -LiteralPath (Join-Path $own 'avds')).Path
$data = (Resolve-Path -LiteralPath (Join-Path $own 'device')).Path
$ini = (Resolve-Path -LiteralPath (Join-Path $avds 'ANEBPlayerQual01.ini')).Path
foreach ($p in @($own,$avds,$data,$ini)) {
    if ((Get-Item -Force -LiteralPath $p).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected reparse point' }
}
if ($data -ne [IO.Path]::GetFullPath((Join-Path $own 'device')) -or
    $avds -ne [IO.Path]::GetFullPath((Join-Path $own 'avds')) -or
    $ini -ne [IO.Path]::GetFullPath((Join-Path $avds 'ANEBPlayerQual01.ini'))) { throw 'Unexpected AVD storage layout' }
$configPath = @((Get-Content -LiteralPath $ini) | Where-Object { $_ -match '^path=' })
if ($configPath.Count -ne 1 -or $configPath[0].Substring(5) -ne $data) { throw 'Unexpected AVD data path' }
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$manager = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin\avdmanager.bat'
$serial = 'emulator-5588'
$actual = @(& $adb -s $serial emu avd name)
if ($LASTEXITCODE -ne 0 -or $actual[0].Trim() -cne 'ANEBPlayerQual01') { throw 'Refusing to stop an unrecognized emulator' }
$running = @(& $adb -s $serial shell pidof com.aneb.lab.liveplayer)
if (($running -join '').Trim()) { throw 'QA app still running; finish its own cleanup first' }
$runningV3 = @(& $adb -s $serial shell pidof com.aneb.lab.liveplayerv3)
if (($runningV3 -join '').Trim()) { throw 'V3 QA app still running; finish its own cleanup first' }
& $adb -s $serial emu kill
$killRc = $LASTEXITCODE
$stillListed = $true
for ($i=0; $i -lt 40 -and $stillListed; $i++) {
    Start-Sleep -Milliseconds 500
    $stillListed = ((& $adb devices) -join "`n") -match '(?m)^emulator-5588\s'
}
if ($killRc -ne 0 -or $stillListed) { throw 'Emulator shutdown not verified; did not remove storage' }
$env:ANDROID_AVD_HOME = $avds
& $manager delete avd -n ANEBPlayerQual01
$deleteRc = $LASTEXITCODE
$result = [ordered]@{ avd='ANEBPlayerQual01'; emulator_stop_rc=$killRc; emulator_absent=(-not $stillListed);
    probe_process_absent_before_shutdown=$true; avd_delete_rc=$deleteRc; descriptor_absent=(-not (Test-Path -LiteralPath $ini));
    private_guest_storage_absent=(-not (Test-Path -LiteralPath $data)); utc=[datetime]::UtcNow.ToString('o') }
$result | ConvertTo-Json | Out-File -LiteralPath $receipt -Encoding utf8
if ($deleteRc -ne 0 -or -not $result.descriptor_absent -or -not $result.private_guest_storage_absent) { throw 'Storage cleanup not verified; consult the receipt' }
