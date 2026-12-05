$ErrorActionPreference='Stop'
$src=$PSScriptRoot
$root='C:\Temp\aneb-live-player-probe-v3'
$work=Join-Path $root ('build-'+[guid]::NewGuid().ToString('N'))
$null=New-Item -ItemType Directory -Path "$work/classes","$work/dex" -Force
$bt=Join-Path $env:ANDROID_HOME 'build-tools/35.0.0'
$platform=Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
function Run([string]$exe,[string[]]$argv){ & $exe @argv; if($LASTEXITCODE -ne 0){throw "$exe returned $LASTEXITCODE"} }
$shared=Join-Path (Split-Path $src) 'live-panel'
$files=@(Get-ChildItem -LiteralPath "$src/src","$shared/src","$shared/android" -Filter '*.java' -Recurse | ForEach-Object FullName)
Run javac (@('-encoding','UTF-8','--release','8','-classpath',$platform,'-d',"$work/classes")+$files)
Run jar @('cf',"$work/classes.jar",'-C',"$work/classes",'.')
Run "$bt/d8.bat" @('--min-api','26','--lib',$platform,'--output',"$work/dex","$work/classes.jar")
Run "$bt/aapt2.exe" @('link','-I',$platform,'--manifest',"$src/AndroidManifest.xml",'-o',"$work/raw.apk")
Run python @("$src/make_fixture.py","$work/assets")
Run jar @('uf',"$work/raw.apk",'-C',$work,'assets')
Run jar @('uf',"$work/raw.apk",'-C',"$work/dex",'classes.dex')
Run "$bt/zipalign.exe" @('-p','4',"$work/raw.apk","$work/aligned.apk")
$key=Join-Path $root 'debug-only.jks'
if(!(Test-Path -LiteralPath $key)){Run keytool @('-genkeypair','-keystore',$key,'-storepass','android','-keypass','android','-alias','androiddebugkey','-keyalg','RSA','-keysize','2048','-validity','365','-dname','CN=ANEB temporary lab') }
$out=Join-Path $root 'official-player-key-debug.apk'
if(Test-Path -LiteralPath $out){ throw 'Refusing to replace an existing owned-window diagnostic APK.' }
Run "$bt/apksigner.bat" @('sign','--ks',$key,'--ks-pass','pass:android','--key-pass','pass:android','--out',"$work/signed.apk","$work/aligned.apk")
Run "$bt/apksigner.bat" @('verify','--verbose',"$work/signed.apk")
Copy-Item -LiteralPath "$work/signed.apk" -Destination $out
Get-FileHash -LiteralPath $out
