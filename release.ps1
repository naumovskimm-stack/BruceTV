# Publishes an update the TV can install from Control Center > Updates:
#   .\release.ps1 -Version 2.2 -Notes "- Thing one`n- Thing two"      (or -NotesFile notes.md)
#   .\release.ps1 -Version 2.2 -NotesFile notes.md -Apk <file>        (publish a file that is already built)
# Without -Apk it bumps versionName/versionCode in app/build.gradle and builds first.
# The file and notes go up as a draft (only the project's own people see it). GitHub's robot then makes the public
# release from it (.github/workflows/publish.yml), so the release doesn't show the name of who ran this script.
# The notes show in the TV's "What's new" window. The app is always attached as bruce-tv.apk,
# so releases/latest/download/bruce-tv.apk is the newest version. Don't change that name: the Downloader code uses it.
param([Parameter(Mandatory)][string]$Version, [string]$Notes = "", [string]$NotesFile = "", [string]$Apk = "")
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"   # the progress bar makes downloads very slow in Windows PowerShell
Set-Location $PSScriptRoot
$repo = "bruce-tv-launcher/BruceTV"   # the source repo itself; keep in sync with Updater.REPO
$tag = "v$Version"
$draft = "upload-v$Version"
function Assert-Ok([string]$Problem) { if ($LASTEXITCODE -ne 0) { throw $Problem } }

# Everything that can be checked before building or uploading
if ($Version -notmatch '^[0-9]+(\.[0-9]+)*\z') { throw "The version may only have digits and dots, like 4.9." }
if ($NotesFile) { $Notes = Get-Content $NotesFile -Raw -Encoding UTF8 }
if (-not "$Notes".Trim()) { throw "Give the release some notes (-Notes or -NotesFile): the TV shows them before updating." }
if ($Apk -and -not (Test-Path $Apk -PathType Leaf)) { throw "There is no file $Apk." }
$state = gh api "repos/$repo/actions/workflows/publish.yml" --jq .state
Assert-Ok "GitHub doesn't have publish.yml yet. Push .github/workflows/publish.yml to main first."
if ($state -ne "active") { throw "The Publish workflow is switched off on GitHub ($state). Enable it on the Actions page." }
$json = gh release list --repo $repo --limit 100 --json "tagName,isDraft"
Assert-Ok "Couldn't read the list of releases."
$releases = $json | ConvertFrom-Json
if ($releases | Where-Object { $_.tagName -eq $tag -and -not $_.isDraft }) { throw "$tag is already published." }

if (-not $Apk) {
    $g = Get-Content app\build.gradle -Raw
    $code = [int]([regex]::Match($g, "versionCode (\d+)").Groups[1].Value)
    if ($g -match "versionName '$([regex]::Escape($Version))'") { "Version $Version is already in build.gradle, rebuilding it." }
    else { $code++ }
    $g = $g -replace "versionCode \d+", "versionCode $code" -replace "versionName '[^']*'", "versionName '$Version'"
    Set-Content app\build.gradle $g -NoNewline

    & "$PSScriptRoot\build.ps1" -NoInstall
    Assert-Ok "The build failed."
    $Apk = "app\build\outputs\apk\release\app-release.apk"
}

# The TV compares the release number with the version inside the app: if they differ, it would offer the update forever.
$aapt = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools\*\aapt2.exe" | Select-Object -Last 1
if (-not $aapt) { throw "aapt2 not found: install the Android SDK build-tools, they are needed to check the version in the app." }
$badging = (& $aapt.FullName dump badging $Apk) -join "`n"
Assert-Ok "$Apk can't be read as an Android app."
$inside = [regex]::Match($badging, "versionName='([^']*)'").Groups[1].Value
if ($inside -ne $Version) { throw "$Apk is version $inside, not $Version." }

$tmp = Join-Path $env:TEMP "bruce-tv-release-$([guid]::NewGuid())"
New-Item -ItemType Directory $tmp | Out-Null
$run = $null
$runDeleted = $false
try {
    $file = "$tmp\bruce-tv.apk"
    Copy-Item $Apk $file
    $sha = (Get-FileHash $file -Algorithm SHA256).Hash.ToLower()
    [IO.File]::WriteAllText("$tmp\notes.md", $Notes)   # UTF-8; a file, because quotes get lost on the command line

    # 1. The draft
    if ($releases | Where-Object { $_.tagName -eq $draft -and $_.isDraft }) {
        "Replacing the draft $draft from an earlier try."
        gh release delete $draft --repo $repo --yes
        Assert-Ok "Couldn't delete the old draft $draft."
    }
    gh release create $draft $file --repo $repo --draft --target main --title "Upload $Version" --notes-file "$tmp\notes.md"
    Assert-Ok "Couldn't upload the draft $draft. Nothing was published."

    # 2. GitHub's robot publishes it
    $before = @(gh run list --repo $repo --workflow publish.yml --limit 50 --json databaseId --jq ".[].databaseId")
    Assert-Ok "Couldn't read the list of workflow runs. Nothing was published; the draft $draft is still there."
    gh workflow run publish.yml --repo $repo --ref main -f "version=$Version"
    Assert-Ok "Couldn't start the Publish workflow. Nothing was published; the draft $draft is still there."
    $limit = (Get-Date).AddMinutes(2)
    while (-not $run -and (Get-Date) -lt $limit) {
        Start-Sleep 3
        $run = gh run list --repo $repo --workflow publish.yml --limit 50 --json databaseId --jq ".[].databaseId" |
            Where-Object { $_ -notin $before } | Select-Object -First 1
    }
    if (-not $run) { throw "The Publish workflow was started but its run doesn't show up. Look at https://github.com/$repo/actions, and delete the run there when it is done: its page shows your account name." }

    "Waiting for GitHub to publish $tag (run $run) ..."
    $limit = (Get-Date).AddMinutes(15)
    $result = ""
    while (-not $result -and (Get-Date) -lt $limit) {
        Start-Sleep 5
        $info = gh run view $run --repo $repo --json "status,conclusion" | ConvertFrom-Json
        if ($info.status -eq "completed") { $result = $info.conclusion }
    }
    if (-not $result) { throw "The Publish workflow isn't done after 15 minutes. Look at https://github.com/$repo/actions/runs/$run" }
    if ($result -ne "success") {
        gh run view $run --repo $repo --log-failed
        throw "The Publish workflow ended with: $result. The reason is in the log above. Check https://github.com/$repo/releases before trying again."
    }

    # 3. What everyone gets now: the same link as the Downloader code, without signing in
    $public = ""
    foreach ($try in 1..6) {
        try {
            Invoke-WebRequest "https://github.com/$repo/releases/latest/download/bruce-tv.apk" -OutFile "$tmp\public.apk" -UseBasicParsing
            $public = (Get-FileHash "$tmp\public.apk" -Algorithm SHA256).Hash.ToLower()
        } catch { "Try ${try}: $($_.Exception.Message)" }
        if ($public -eq $sha) { break }
        if ($try -lt 6) { Start-Sleep 10 }
    }
    if ($public -ne $sha) { throw "CHECK THE RELEASE: the public file is not the one you published. Public: '$public', yours: '$sha'." }
    $author = gh api "repos/$repo/releases/tags/$tag" --jq .author.login
    Assert-Ok "$tag is public and the file is right, but its author couldn't be read. Look at the release page."
    if ($author -ne "github-actions[bot]") { throw "$tag is public and the file is right, but GitHub shows $author as its author." }
}
finally {
    # The page of the run shows the account that started it, so it goes away, also when something failed.
    if ($run) {
        gh run delete $run --repo $repo
        $runDeleted = $LASTEXITCODE -eq 0
        if (-not $runDeleted) { Write-Warning "Delete the run by hand when it is done, its page shows your account name: gh run delete $run --repo $repo" }
    }
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
if (-not $runDeleted) { throw "$tag is public and the file is right, but the workflow run $run is still there (see the warning above)." }
"RELEASED $tag, SHA-256 $sha. If app/build.gradle changed, commit it."
