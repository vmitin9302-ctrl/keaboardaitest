# Скачивает llama.cpp нужной версии в app/src/main/cpp/llama.cpp.
# Нужно один раз перед первой сборкой (и после чистой клонирования репозитория).
param(
    [string]$Version = "v1.1.1"
)

$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$target = Join-Path $root "app/src/main/cpp/llama.cpp"
$archive = Join-Path $env:TEMP "llama-$Version.tar.gz"

if (Test-Path $target) {
    Write-Host "llama.cpp уже на месте: $target"
    exit 0
}

Write-Host "Скачивание llama.cpp $Version ..."
$url = "https://github.com/ggml-org/llama.cpp/archive/refs/tags/$Version.tar.gz"
Invoke-WebRequest -Uri $url -OutFile $archive -UseBasicParsing

Write-Host "Распаковка ..."
$extract = Join-Path $env:TEMP "llama-$Version"
if (Test-Path $extract) { Remove-Item $extract -Recurse -Force }
New-Item -ItemType Directory -Force $extract | Out-Null
tar -xzf $archive -C $extract

$inner = Get-ChildItem $extract -Directory | Select-Object -First 1
if (-not $inner) { throw "Архив пуст: $archive" }

Move-Item $inner.FullName $target
Write-Host "Готово: $target"
