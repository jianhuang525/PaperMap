#requires -Version 7.0
# Prepare is local. Verify uses public metadata. Only Publish writes to GitHub.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$')][string]$Version,
    [ValidateSet('Prepare','Verify','Publish')][string]$Mode='Prepare'
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$repo='jianhuang525/PaperMap'
$api="https://api.github.com/repos/$repo"
$tag="v$Version"
$branch="release/$tag"
$name="PaperMap-$Version-win64-Setup.exe"
$exe=Get-Item -LiteralPath (Join-Path $root "release/$name")
$checksum=$exe.FullName+'.sha256'
if ($exe.VersionInfo.ProductName -cne 'PaperMap' -or $exe.VersionInfo.FileVersion -cne $Version) {
    throw 'Windows installer product or file version does not match.'
}
$hash=(Get-FileHash -LiteralPath $exe.FullName -Algorithm SHA256).Hash
$line="$hash  $name"
if ($Mode -eq 'Prepare' -and !(Test-Path -LiteralPath $checksum)) {
    $line | Out-File -LiteralPath $checksum -Encoding ascii -NoClobber
}
if ([IO.File]::ReadAllText($checksum).TrimEnd([char[]]"`r`n") -cne $line) {
    throw 'Wrong checksum or filename. Nothing was overwritten.'
}
$files=@($exe,(Get-Item -LiteralPath $checksum))
$digests=@($hash,(Get-FileHash -LiteralPath $checksum -Algorithm SHA256).Hash)
if ($Mode -eq 'Prepare') {
    $files | Select-Object Name,Length
    $line
    return
}

function Get-PaperMapMetadata([string]$Path) {
    # Fixed GitHub repository. No credentials required for verification.
    $json = & curl.exe --silent --show-error --fail --max-filesize 1048576 --proto '=https' "$api/$Path"
    if ($LASTEXITCODE) { throw "Could not read GitHub metadata for $Path." }
    ($json -join "`n") | ConvertFrom-Json
}
function Assert-PaperMapAssets($Release) {
    if ($Release.tag_name -cne $tag -or $Release.prerelease -or $Release.assets.Count -ne 2) {
        throw 'Expected exactly the installer and its checksum for this stable version.'
    }
    for ($i=0; $i -lt $files.Count; $i++) {
        $file=$files[$i]
        $asset=@($Release.assets | Where-Object name -CEQ $file.Name)
        if ($asset.Count -ne 1 -or $asset[0].state -ne 'uploaded' -or
            $asset[0].size -ne $file.Length -or $asset[0].digest -ne "sha256:$($digests[$i])") {
            throw "GitHub does not match the local file: $($file.Name)"
        }
    }
}
function Get-PaperMapTree([string]$Ref) {
    $tree=git -C $root rev-parse --verify "$Ref^{tree}"
    if ($LASTEXITCODE -or $tree -notmatch '^[a-f0-9]{40}$') {throw "Missing local source: $Ref"}
    $tree
}

if ($Mode -eq 'Publish') {
    # Only submit binaries for an already reviewed, synchronized source tree.
    $changes=git -C $root status --porcelain
    if ($LASTEXITCODE -or $changes) {throw 'Commit the reviewed source before publishing.'}
    $tree=Get-PaperMapTree HEAD
    $head=Get-PaperMapMetadata 'commits/main'
    if ($head.commit.tree.sha -cne $tree) {throw 'Sync the reviewed source to GitHub main first.'}
    $latest=Get-PaperMapMetadata 'releases/latest'
    if ([version]$Version -le [version]$latest.tag_name.TrimStart('v')) {throw 'Use a new version. Never replace a release.'}
    $manifest=Get-Content -LiteralPath "$PSScriptRoot/MANIFEST.MF"
    $installer=Get-Content -LiteralPath "$PSScriptRoot/setup.nsi"
    if ($manifest -cnotcontains "Bundle-Version: $Version" -or $installer -cnotcontains "OutFile `"../release/$name`"") {
        throw 'Review the package version in MANIFEST.MF and setup.nsi.'
    }
    $log=Get-Content -LiteralPath "$root/CHANGELOG.md" -Raw -Encoding utf8
    $section=[regex]::Match($log,"(?ms)^## $([regex]::Escape($Version))\r?`n(.+?)(?=^## |\z)")
    if (!$section.Success -or !$section.Groups[1].Value.Trim()) {throw 'Add release notes to CHANGELOG.md.'}
    if (!$env:GH_TOKEN) {throw 'Publish needs GH_TOKEN in this session. Alternatively use the release form, then Verify.'}
    $auth=@{Headers=@{Authorization="Bearer $env:GH_TOKEN"}; MaximumRedirection=0}
    $commit=$head.sha
    if ($commit -notmatch '^[a-f0-9]{40}$') {throw 'No main commit.'}
    foreach ($ref in @("tags/$tag","heads/$branch")) {
        $existing=Invoke-RestMethod @auth -Uri "$api/git/ref/$ref" -SkipHttpErrorCheck -StatusCodeVariable status
        if ($status -eq 200) {
            if ($ref -like 'tags/*' -or $existing.object.sha -cne $commit) {throw "Ref already exists: $ref"}
        } elseif ($status -eq 404) {
            if ($ref -like 'heads/*') {
                $newRef=@{ref="refs/$ref";sha=$commit} | ConvertTo-Json
                $null=Invoke-RestMethod @auth -Method Post -Uri "$api/git/refs" -ContentType 'application/json' -Body $newRef
            }
        } else {throw "Cannot inspect $ref (HTTP $status)"}
    }
    $body=$section.Groups[1].Value.Trim()+"`n`nWindows x64 · $name`n`nSHA256 `n`n    $hash"
    $payload=@{tag_name=$tag;target_commitish=$commit;name="PaperMap $Version · Windows x64";body=$body;draft=$true;prerelease=$false} | ConvertTo-Json
    $draft=Invoke-RestMethod @auth -Method Post -Uri "$api/releases" -ContentType 'application/json; charset=utf-8' -Body $payload
    if (!$draft.draft -or $draft.id -notmatch '^[0-9]+$') {throw 'Could not confirm draft.'}
    $id=$draft.id
    Write-Host "GitHub draft $id. If interrupted, inspect and finish this draft before retrying."
    foreach ($file in $files) {
        $uri="https://uploads.github.com/repos/$repo/releases/$id/assets?name=$($file.Name)"
        $null=Invoke-RestMethod @auth -Method Post -Uri $uri -ContentType 'application/octet-stream' -InFile $file.FullName
    }
    $ready=Invoke-RestMethod @auth -Uri "$api/releases/$id"
    Assert-PaperMapAssets $ready
    if (!$ready.draft -or $ready.target_commitish -cne $commit -or
        (Invoke-RestMethod @auth -Uri "$api/git/ref/heads/$branch").object.sha -cne $commit) {
        throw 'Release target changed. Inspect the draft.'
    }
    $null=Invoke-RestMethod @auth -Method Patch -Uri "$api/releases/$id" -ContentType 'application/json' -Body '{"draft":false,"make_latest":"true"}'
} else {
    git -C $root show-ref --verify --quiet "refs/tags/$tag"
    $tree=if ($LASTEXITCODE -eq 0) {Get-PaperMapTree "refs/tags/$tag"} else {Get-PaperMapTree HEAD}
}
$release=Get-PaperMapMetadata "releases/tags/$tag"
Assert-PaperMapAssets $release
$tagRef=(Get-PaperMapMetadata "git/ref/tags/$tag").object
$branchRef=(Get-PaperMapMetadata "git/ref/heads/$branch").object
if ($release.draft -or $tagRef.type -ne 'commit' -or $tagRef.sha -cne $branchRef.sha -or
    (Get-PaperMapMetadata "git/commits/$($tagRef.sha)").tree.sha -cne $tree) {
    throw 'Check the release, tag, version branch and local source tree.'
}
$isLatest=(Get-PaperMapMetadata 'releases/latest').id -eq $release.id
if ($Mode -eq 'Publish' -and !$isLatest) {throw 'Check the latest release on GitHub.'}
[pscustomobject]@{Release=$release.html_url;Latest=$isLatest;Commit=$tagRef.sha;Installer=$name;Bytes=$exe.Length;SHA256=$hash}
