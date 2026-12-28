# Publishes a version that build.ps1 has already built, then offers it to boxes.
# Boxes only see it after the published file has been downloaded again and matched.
param(
    [Parameter(Mandatory)][int]$VersionCode,
    [Parameter(Mandatory)][string]$VersionName,
    [Parameter(Mandatory)][string]$Message,
    [Parameter(Mandatory)][string]$Notes
)
$repo = 'Crazy240sx/vseebox-home'
$gh = "$env:ProgramFiles\GitHub CLI\gh.exe"
$git = "$env:ProgramFiles\Git\cmd\git.exe"
$trailer = "`n`nCo-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>"
$login = @('-c', 'credential.helper=', '-c',
    "credential.helper=!'C:/Program Files/GitHub CLI/gh.exe' auth git-credential")
function Assert-Exit($step) { if ($LASTEXITCODE -ne 0) { throw "$step failed ($LASTEXITCODE)" } }
function Publish-Commit($text) {
    & $git -C $PSScriptRoot add -A 2>$null
    & $git -C $PSScriptRoot commit -qm ($text + $trailer) 2>$null; Assert-Exit 'commit'
    & $git -C $PSScriptRoot @login push -q origin main; Assert-Exit 'push'
}

$file = "vseebox-home-$VersionName.apk"
$apk = "$PSScriptRoot\build\$file"
$sha = (Get-FileHash $apk).Hash.ToLower()
# The same file under a name that never changes, for releases/latest/download/vSeeBoxHome.apk
$fixed = "$PSScriptRoot\build\vSeeBoxHome.apk"
Copy-Item $apk $fixed
Publish-Commit $Message
& $gh release create "v$VersionName" $apk $fixed -R $repo --target main --title $VersionName --notes $Notes; Assert-Exit 'release'
$url = "https://github.com/$repo/releases/download/v$VersionName/$file"
$check = "$PSScriptRoot\build\check.apk"
curl.exe -sSL --fail --max-time 40 -o $check $url; Assert-Exit 'download'
if ((Get-FileHash $check).Hash.ToLower() -ne $sha) { throw 'The published file does not match' }
$json = "{`n  `"versionCode`": $VersionCode,`n  `"versionName`": `"$VersionName`",`n  `"apk`": `"$url`",`n  `"sha256`": `"$sha`"`n}`n"
[IO.File]::WriteAllText("$PSScriptRoot\version.json", $json)
Publish-Commit "Offer version $VersionName to boxes"
"Published $VersionName, sha256 $sha"
