$url = 'https://github.com/Genymobile/scrcpy/releases/download/v2.7/scrcpy-win64-v2.7.zip'
$destZip = 'c:\dich\tools\scrcpy.zip'
$toolsDir = 'c:\dich\tools'

if (-not (Test-Path $toolsDir)) {
    New-Item -ItemType Directory -Force -Path $toolsDir | Out-Null
}

$scrcpyExe = Get-ChildItem -Path $toolsDir -Recurse -Filter 'scrcpy.exe' -ErrorAction SilentlyContinue
if ($scrcpyExe) {
    Write-Output "Scrcpy already exists at $($scrcpyExe.FullName)"
    exit 0
}

Write-Output "Downloading portable scrcpy v2.7 from GitHub..."
Invoke-WebRequest -Uri $url -OutFile $destZip -UseBasicParsing
Write-Output "Extracting scrcpy..."
Expand-Archive -Path $destZip -DestinationPath $toolsDir -Force
Remove-Item $destZip -Force

# Rename extracted folder to clean 'scrcpy'
$extracted = Get-ChildItem -Path $toolsDir -Directory -Filter 'scrcpy-win64-*'
if ($extracted) {
    $target = Join-Path $toolsDir 'scrcpy'
    if (Test-Path $target) { Remove-Item $target -Recurse -Force }
    Rename-Item -Path $extracted.FullName -NewName 'scrcpy'
}

$scrcpyExe = Get-ChildItem -Path $toolsDir -Recurse -Filter 'scrcpy.exe'
Write-Output "Scrcpy installed successfully at: $($scrcpyExe.FullName)"
