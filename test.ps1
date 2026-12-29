param(
    [Parameter(Mandatory=$true)][string]$Jdk,
    [Parameter(Mandatory=$true)][string]$Platform
)
$ErrorActionPreference='Stop'
$classes=Join-Path $env:TEMP ('PyUSB-tests-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $classes | Out-Null
$jar=Join-Path $Platform 'android.jar'
$sources=Get-ChildItem -Path "$PSScriptRoot\*.java","$PSScriptRoot\tests\*.java" -File |
    Select-Object -ExpandProperty FullName
& "$Jdk\bin\javac.exe" -encoding UTF-8 --release 8 -classpath $jar -d $classes $sources
if ($LASTEXITCODE -ne 0) {throw 'Cannot compile test suite'}
foreach ($suite in 'GadgetTest','KeyTextTest','RootLinkTest') {
    & "$Jdk\bin\java.exe" -classpath "$classes;$jar" "local.pyusb.transfer.$suite"
    if ($LASTEXITCODE -ne 0) {throw "Test failed: $suite"}
}
