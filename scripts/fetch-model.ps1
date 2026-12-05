# Кладёт маленькую GGUF-модель в assets, чтобы собрать APK «всё включено».
# Без этого файла APK собирается лёгким, а модель скачивается из настроек.
param(
    [string]$ModelId = "qwen2.5-0.5b"
)

$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$models = @{
    "qwen2.5-0.5b" = @{
        File = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        Url  = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
    }
}

if (-not $models.ContainsKey($ModelId)) {
    throw "Неизвестная модель: $ModelId (доступно: $($models.Keys -join ', '))"
}

$dir = Join-Path $root "app/src/main/assets/models"
New-Item -ItemType Directory -Force $dir | Out-Null
$target = Join-Path $dir $models[$ModelId].File

if (Test-Path $target) {
    Write-Host "Модель уже на месте: $target"
    exit 0
}

Write-Host "Скачивание $ModelId (~470 МБ) ..."
Invoke-WebRequest -Uri $models[$ModelId].Url -OutFile $target -UseBasicParsing
Write-Host "Готово: $target"
