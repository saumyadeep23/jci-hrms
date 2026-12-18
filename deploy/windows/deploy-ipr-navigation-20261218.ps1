[CmdletBinding()]
param([string]$FrontendUri='http://127.0.0.1:8090')
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$release=Join-Path $root 'frontend/releases/ipr-navigation-20261218'
$target=Join-Path $root 'frontend/dist'
$backup=Join-Path $root ('backups/ipr-navigation-20261218-'+(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
function Fetch-Local([string]$uri) {
    $request=[Net.HttpWebRequest]::Create($uri)
    $request.Proxy=$null; $request.Timeout=10000
    $response=$null; $reader=$null
    try { $response=$request.GetResponse(); $reader=New-Object IO.StreamReader($response.GetResponseStream()); return $reader.ReadToEnd() }
    finally { if($reader){$reader.Dispose()}; if($response){$response.Close()} }
}
if(-not(Test-Path -LiteralPath (Join-Path $target 'index.html'))){throw 'Installed frontend not found.'}
$entries=ConvertFrom-Json -InputObject (Get-Content -LiteralPath (Join-Path $release 'release-manifest.json') -Raw)
$prefix=[IO.Path]::GetFullPath($release)+[IO.Path]::DirectorySeparatorChar
foreach($entry in $entries){
    if($entry.path -isnot [string]){throw 'Invalid release manifest path.'}
    $file=[IO.Path]::GetFullPath((Join-Path $release $entry.path))
    if(-not $file.StartsWith($prefix,[StringComparison]::OrdinalIgnoreCase)){throw 'Release path outside package.'}
    if((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $entry.sha256){throw "Checksum mismatch: $($entry.path)"}
}
$null=Fetch-Local ($FrontendUri+'/')
Copy-Item -LiteralPath $target -Destination $backup -Recurse
try {
    # Keep old hashed assets available to already-open tabs; publish the new entrypoint last.
    foreach($entry in $entries | Where-Object { $_.path -notin @('index.html','sw.js') }) {
        $destination=Join-Path $target $entry.path
        $null=New-Item -ItemType Directory -Path (Split-Path $destination -Parent) -Force
        Copy-Item -LiteralPath (Join-Path $release $entry.path) -Destination $destination -Force
    }
    foreach($name in @('index.html','sw.js')){
        $destination=Join-Path $target $name
        $staged=$destination+'.ipr-navigation-new'
        Copy-Item -LiteralPath (Join-Path $release $name) -Destination $staged -Force
        if(Test-Path -LiteralPath $destination){[IO.File]::Replace($staged,$destination,(Join-Path $backup ($name+'.entrypoint-before')))}else{[IO.File]::Move($staged,$destination)}
    }
    foreach($entry in $entries){
        if((Get-FileHash -LiteralPath (Join-Path $target $entry.path) -Algorithm SHA256).Hash -ne $entry.sha256){throw "Installed checksum mismatch: $($entry.path)"}
    }
    $expected=Get-Content -LiteralPath (Join-Path $release 'index.html') -Raw
    if((Fetch-Local ($FrontendUri+'/')) -ne $expected){throw 'Served frontend entrypoint differs from release.'}
    $asset=[regex]::Match($expected,'src="(/assets/[^"]+\.js)"').Groups[1].Value
    if(-not $asset){throw 'Built JavaScript entrypoint missing.'}
    $null=Fetch-Local ($FrontendUri+$asset)
    Write-Output "SUCCESS: IPR employee navigation frontend published. Backup: $backup"
} catch {
    Get-ChildItem -LiteralPath $backup -Force | Copy-Item -Destination $target -Recurse -Force
    throw "Frontend rolled back from $backup. $($_.Exception.Message)"
}
