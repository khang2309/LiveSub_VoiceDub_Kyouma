param(
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$dist = Join-Path $root 'dist'
$packageName = 'LiveSub-Studio-Full-Models'
$stage = Join-Path $dist $packageName
$archive = Join-Path $dist "$packageName.zip"
$release = Join-Path $root 'src-tauri\target\release'

function Assert-File([string]$relativePath, [long]$minimumBytes) {
    $path = Join-Path $root $relativePath
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "Missing required package file: $relativePath"
    }
    $length = (Get-Item -LiteralPath $path).Length
    if ($length -lt $minimumBytes) {
        throw "Invalid package file: $relativePath ($length bytes)"
    }
}

$required = @(
    @('models\vieneu\config.json', 500),
    @('models\vieneu\tokenizer.json', 5000),
    @('models\vieneu\vieneu_prefill.onnx', 100000),
    @('models\vieneu\vieneu_decode_step.onnx', 100000),
    @('models\vieneu\vieneu_acoustic_cached.onnx', 1000000),
    @('models\vieneu\vieneu_backbone_shared.data', 100000000),
    @('models\vieneu\sea_g2p.bin', 1000000),
    @('models\vieneu_heads\text_emb.bin', 100000),
    @('models\moss_codec\moss_audio_tokenizer_decode_full.onnx', 500000),
    @('models\moss_codec\moss_audio_tokenizer_decode_step.onnx', 300000),
    @('models\moss_codec\moss_audio_tokenizer_decode_shared.data', 30000000),
    @('models\whisper\ggml-large-v3-turbo-q5_0.bin', 100000000),
    @('models\whisper\ggml-base.bin', 50000000),
    @('models\whisper\ggml-base.en.bin', 50000000),
    @('models\whisper\cuda\Release\whisper-server.exe', 100000),
    @('models\whisper\cuda\Release\whisper.dll', 100000),
    @('models\whisper\cuda\Release\ggml-cuda.dll', 100000000),
    @('models\ocr\ch_PP-OCRv4_det_infer.onnx', 1000000),
    @('models\ocr\vietocr_viesvtr_v7.onnx', 1000000),
    @('models\ocr\vietocr_keys.txt', 100),
    @('DirectML.dll', 100000),
    @('onnxruntime_providers_shared.dll', 1000),
    @('onnxruntime_providers_cuda.dll', 1000000)
)

foreach ($entry in $required) {
    Assert-File $entry[0] ([long]$entry[1])
}

if (-not $SkipBuild) {
    & npm --prefix (Join-Path $root 'frontend') run build
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed.' }
    Push-Location $root
    try {
        & npx '@tauri-apps/cli' build --no-bundle
        if ($LASTEXITCODE -ne 0) { throw 'Tauri release build failed.' }
    } finally {
        Pop-Location
    }
}

$exe = Join-Path $release 'livesub-desktop.exe'
if (-not (Test-Path -LiteralPath $exe -PathType Leaf)) {
    throw "Missing release executable: $exe"
}

New-Item -ItemType Directory -Path $dist -Force | Out-Null
if (Test-Path -LiteralPath $stage) {
    $resolvedStage = (Resolve-Path -LiteralPath $stage).Path
    if (-not $resolvedStage.StartsWith($dist, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Unsafe staging path: $resolvedStage"
    }
    Remove-Item -LiteralPath $resolvedStage -Recurse -Force
}
if (Test-Path -LiteralPath $archive) {
    Remove-Item -LiteralPath $archive -Force
}

New-Item -ItemType Directory -Path $stage -Force | Out-Null
Copy-Item -LiteralPath $exe -Destination (Join-Path $stage 'LiveSub Studio.exe')
Copy-Item -LiteralPath (Join-Path $root 'public') -Destination (Join-Path $stage 'public') -Recurse
Copy-Item -LiteralPath (Join-Path $root 'rust\setup-models.ps1') -Destination (New-Item -ItemType Directory -Path (Join-Path $stage 'rust') -Force).FullName

foreach ($modelDirectory in @('ocr', 'vieneu', 'vieneu_heads', 'moss_codec')) {
    $modelTarget = New-Item -ItemType Directory -Path (Join-Path $stage "models\$modelDirectory") -Force
    Copy-Item -Path (Join-Path $root "models\$modelDirectory\*") -Destination $modelTarget.FullName -Recurse
}

$whisperTarget = New-Item -ItemType Directory -Path (Join-Path $stage 'models\whisper') -Force
Copy-Item -Path (Join-Path $root 'models\whisper\*.bin') -Destination $whisperTarget.FullName
$whisperRuntime = New-Item -ItemType Directory -Path (Join-Path $stage 'models\whisper\cuda\Release') -Force
Copy-Item -Path (Join-Path $root 'models\whisper\cuda\Release\*.dll') -Destination $whisperRuntime.FullName
Copy-Item -LiteralPath (Join-Path $root 'models\whisper\cuda\Release\whisper-server.exe') -Destination $whisperRuntime.FullName

foreach ($runtime in @(
    'DirectML.dll',
    'onnxruntime_providers_shared.dll',
    'onnxruntime_providers_cuda.dll',
    'onnxruntime_providers_tensorrt.dll',
    'onnxruntime_providers_nv_tensorrt_rtx.dll'
)) {
    Copy-Item -LiteralPath (Join-Path $root $runtime) -Destination $stage
}

$instructions = @'
LiveSub Studio - Full Models Portable

1. Extract the entire ZIP to a local drive (NTFS recommended).
2. Keep the models, public and rust folders beside "LiveSub Studio.exe".
3. Run "LiveSub Studio.exe". No model download is required.
4. NVIDIA CUDA is preferred. DirectML/CPU fallback depends on the selected engine.

Do not move only the EXE away from this folder; model paths are relative to it.
'@
Set-Content -LiteralPath (Join-Path $stage 'README-OFFLINE.txt') -Value $instructions -Encoding UTF8

$manifestPath = Join-Path $stage 'SHA256SUMS.txt'
$manifestLines = Get-ChildItem -LiteralPath $stage -Recurse -File |
    Where-Object { $_.FullName -ne $manifestPath } |
    Sort-Object FullName |
    ForEach-Object {
        $relative = $_.FullName.Substring($stage.Length + 1).Replace('\', '/')
        $hash = (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        "$hash  $relative"
    }
Set-Content -LiteralPath $manifestPath -Value $manifestLines -Encoding ASCII

Push-Location $dist
try {
    & tar.exe -a -c -f $archive $packageName
    if ($LASTEXITCODE -ne 0) { throw 'ZIP packaging failed.' }
} finally {
    Pop-Location
}

$archiveHash = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant()
Set-Content -LiteralPath "$archive.sha256" -Value "$archiveHash  $packageName.zip" -Encoding ASCII

Write-Host "FULL PACKAGE: $archive"
Write-Host "SHA256: $archiveHash"
Write-Host "SIZE: $((Get-Item -LiteralPath $archive).Length) bytes"
