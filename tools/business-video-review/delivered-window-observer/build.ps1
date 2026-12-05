param([string]$ProductApk,[switch]$PlaylistTrial)
$ErrorActionPreference='Stop'
$work=Join-Path ([System.IO.Path]::GetTempPath()) ('aneb-delivered-window-'+[guid]::NewGuid().ToString('N'))
$null=New-Item -ItemType Directory -Path "$work/classes","$work/dex" -Force
$bt=Join-Path $env:ANDROID_HOME 'build-tools/35.0.0'
$platform=Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
$key=Join-Path $env:USERPROFILE '.android/debug.keystore'
function Run([string]$exe,[string[]]$argv){ & $exe @argv; if($LASTEXITCODE -ne 0){throw "$exe returned $LASTEXITCODE"} }
function Cert([string]$apk){
  $lines=@(Run "$bt/apksigner.bat" @('verify','--print-certs',$apk))
  $matchesCert=@($lines | Where-Object {$_ -match '^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})$'})
  if($matchesCert.Count -ne 1){throw 'Unable to identify signer'}
  return ($matchesCert[0] -split ': ')[1]
}
$cert='6644ddcf728b5bc9efaa07361fc828b9f419d977681000f2e4136c24340b89d9'
if(!$PlaylistTrial){
  if(!$ProductApk -or (Get-FileHash -LiteralPath $ProductApk).Hash.ToLowerInvariant() -ne '894dd2da8ca2c8aaed79e45f1d50d167961b92699249735545bf718751e29271'){throw 'Unexpected product bytes'}
  $cert=Cert $ProductApk
} elseif($ProductApk){throw 'Trial observer is an independent build; the controller verifies the separate candidate SHA, package and signature before installation'}
if($cert -ne '6644ddcf728b5bc9efaa07361fc828b9f419d977681000f2e4136c24340b89d9'){throw 'Unexpected product signer'}
if(!(Test-Path -LiteralPath $key -PathType Leaf)){throw 'Existing standard test signer missing; will not create or replace it'}
$src="$PSScriptRoot/Observer.java"
$manifest="$PSScriptRoot/AndroidManifest.xml"
if($PlaylistTrial){
  foreach($leaf in 'Observer.java','AndroidManifest.xml'){
    $text=[IO.File]::ReadAllText((Join-Path $PSScriptRoot $leaf))
    if(([regex]::Matches($text,'com\.aneb\.probe\.prototype')).Count -ne 1){throw "Ambiguous package identity: $leaf"}
    [IO.File]::WriteAllText((Join-Path $work $leaf),$text.Replace('com.aneb.probe.prototype','com.aneb.probe.playlisttrial'),[Text.UTF8Encoding]::new($false))
  }
  $src=Join-Path $work 'Observer.java'
  $manifest=Join-Path $work 'AndroidManifest.xml'
}
Run javac @('-encoding','UTF-8','--release','8','-classpath',$platform,'-d',"$work/classes",$src)
Run jar @('cf',"$work/classes.jar",'-C',"$work/classes",'.')
Run "$bt/d8.bat" @('--min-api','26','--lib',$platform,'--output',"$work/dex","$work/classes.jar")
Run "$bt/aapt2.exe" @('link','-I',$platform,'--manifest',$manifest,'-o',"$work/raw.apk")
Run jar @('uf',"$work/raw.apk",'-C',"$work/dex",'classes.dex')
Run "$bt/zipalign.exe" @('-p','4',"$work/raw.apk","$work/aligned.apk")
$out=Join-Path $work 'delivered-window-observer.apk'
Run "$bt/apksigner.bat" @('sign','--ks',$key,'--ks-key-alias','androiddebugkey','--ks-pass','pass:android','--key-pass','pass:android','--out',$out,"$work/aligned.apk")
if((Cert $out) -ne $cert){throw 'Instrumentation signer differs from delivered product'}
Write-Output "APK=$out"
Write-Output "CERT_SHA256=$cert"
Write-Output "APK_SHA256=$((Get-FileHash -LiteralPath $out).Hash.ToLowerInvariant())"
