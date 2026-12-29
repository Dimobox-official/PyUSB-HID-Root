param(
    [Parameter(Mandatory=$true)][string]$Jdk,
    [Parameter(Mandatory=$true)][string]$Tools,
    [Parameter(Mandatory=$true)][string]$Platform
)
$ErrorActionPreference='Stop'
function Invoke-BuildStep($binary, [string[]]$arguments) {
    & $binary @arguments
    if ($LASTEXITCODE -ne 0) {throw "Build failed: $binary"}
}
$build=Join-Path $env:TEMP ('PyUSB-build-'+ [Guid]::NewGuid().ToString('N'))
$keys=Join-Path $env:LOCALAPPDATA 'PyUSB-build'
$jar="$Platform\android.jar"
$java="$Jdk\bin\java.exe"
$apk="$PSScriptRoot\PyUSB-Root.apk"
New-Item -ItemType Directory -Force -Path $build,"$build\classes","$build\assets",$keys | Out-Null
$sources=@('HidActivity.java','Transfer.java','KeyText.java','Gadget.java','RootLink.java','RootKeyboard.java')
$manifest="AndroidManifest.xml"
Copy-Item -LiteralPath "$PSScriptRoot\res" -Destination $build -Recurse
Copy-Item -LiteralPath "$PSScriptRoot\$manifest" -Destination "$build\AndroidManifest.xml"
Invoke-BuildStep "$Tools\aapt2.exe" @('compile','--dir',"$build\res",'-o',"$build\res.zip")
Invoke-BuildStep "$Tools\aapt2.exe" @('link','-o',"$build\base.apk",'-I',$jar,'--manifest',"$build\AndroidManifest.xml",'-A',"$build\assets","$build\res.zip")
$compile=@('-encoding','UTF-8','--release','8','-classpath',$jar,'-d',"$build\classes")
foreach ($source in $sources) { $compile += "$PSScriptRoot\$source" }
Invoke-BuildStep "$Jdk\bin\javac.exe" $compile
Invoke-BuildStep "$Jdk\bin\jar.exe" @('cf',"$build\classes.jar",'-C',"$build\classes",'.')
Invoke-BuildStep $java @('-cp',"$Tools\lib\d8.jar",'com.android.tools.r8.D8','--min-api','29','--lib',$jar,'--output',$build,"$build\classes.jar")
Invoke-BuildStep "$Jdk\bin\jar.exe" @('uf',"$build\base.apk",'-C',$build,'classes.dex')
Invoke-BuildStep "$Tools\zipalign.exe" @('-f','4',"$build\base.apk","$build\aligned.apk")
$key="$keys\local.p12"
$pw="$keys\local.pass"
if (!(Test-Path -LiteralPath $key)) {
    $random=New-Object byte[] 32
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($random)
    $rng.Dispose()
    [IO.File]::WriteAllText($pw,[Convert]::ToBase64String($random))
    Invoke-BuildStep "$Jdk\bin\keytool.exe" @('-genkeypair','-keystore',$key,'-storetype','PKCS12','-alias','pyusb','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=PyUSB Local','-storepass:file',$pw)
}
Invoke-BuildStep $java @('-jar',"$Tools\lib\apksigner.jar",'sign','--ks',$key,'--ks-pass',"file:$pw",'--v4-signing-enabled','false','--out',$apk,"$build\aligned.apk")
Invoke-BuildStep $java @('-jar',"$Tools\lib\apksigner.jar",'verify','--verbose',$apk)
Invoke-BuildStep "$Tools\aapt2.exe" @('dump','badging',"$build\aligned.apk")
