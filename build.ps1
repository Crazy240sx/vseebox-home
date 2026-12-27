# Builds and signs the app with the plain Android SDK tools (no Gradle, no libraries).
# The signing key stays outside this repository. Every update must be signed with the same key.
param(
    [int]$VersionCode = 1,
    [string]$VersionName = '0.1',
    [string]$Sdk = "$PSScriptRoot\..\.tools\android-sdk",
    [string]$KeyDir = "$PSScriptRoot\..\signing"
)
$ErrorActionPreference = 'Stop'
function Assert-Exit($step) { if ($LASTEXITCODE -ne 0) { throw "$step failed ($LASTEXITCODE)" } }

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = (Get-ChildItem "$env:ProgramFiles\Microsoft" -Filter 'jdk-17*' | Select-Object -Last 1).FullName
}
$java = "$env:JAVA_HOME\bin"
$bt = "$Sdk\build-tools\35.0.0"
$jar = "$Sdk\platforms\android-35\android.jar"
$app = "$PSScriptRoot\app"
$out = "$PSScriptRoot\build"

if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force "$out\gen", "$out\classes", "$out\dex", "$out\assets" | Out-Null
Copy-Item "$PSScriptRoot\config.json" "$out\assets\config.json"

& "$bt\aapt2.exe" compile --dir "$app\res" -o "$out\res.zip"; Assert-Exit 'aapt2 compile'
& "$bt\aapt2.exe" link -o "$out\base.apk" -I $jar --manifest "$app\AndroidManifest.xml" `
    -A "$out\assets" --java "$out\gen" --min-sdk-version 26 --target-sdk-version 34 `
    --version-code $VersionCode --version-name $VersionName "$out\res.zip"; Assert-Exit 'aapt2 link'

$src = (Get-ChildItem "$app\src", "$out\gen" -Recurse -Filter *.java).FullName
& "$java\javac.exe" -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath "$jar;$bt\core-lambda-stubs.jar" -d "$out\classes" $src; Assert-Exit 'javac'
& "$java\jar.exe" cf "$out\classes.jar" -C "$out\classes" .; Assert-Exit 'jar'
& "$bt\d8.bat" --release --min-api 26 --lib $jar --output "$out\dex" "$out\classes.jar"; Assert-Exit 'd8'
& "$java\jar.exe" uf "$out\base.apk" -C "$out\dex" classes.dex; Assert-Exit 'add dex'
& "$bt\zipalign.exe" -f 4 "$out\base.apk" "$out\aligned.apk"; Assert-Exit 'zipalign'

$apk = "$out\vseebox-home-$VersionName.apk"
& "$bt\apksigner.bat" sign --ks "$KeyDir\release.jks" --ks-key-alias release `
    --ks-pass "file:$KeyDir\password.txt" --out $apk "$out\aligned.apk"; Assert-Exit 'apksigner'
& "$bt\apksigner.bat" verify $apk; Assert-Exit 'verify'
"Built $apk"
"sha256 $((Get-FileHash $apk).Hash.ToLower())"
