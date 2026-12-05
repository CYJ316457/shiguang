#requires -Version 5.1
<#
从已签名 APK 准备 GitHub Release 附件。不构建、不提交、不打标签、不上传。
示例：.\tools\prepare-release.ps1 -ApkPath .\app\build\outputs\apk\release\app-release.apk
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$ApkPath,
    [string]$SdkPath,
    [string]$OutputDirectory,
    [string]$NotesPath,
    [DateTimeOffset]$PublishedAt,
    [Parameter(Mandatory = $true)][long]$PreviousVersionCode
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repositoryRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$apkFile = Get-Item -LiteralPath $ApkPath
if ($apkFile.PSIsContainer -or $apkFile.Extension -ine '.apk') { throw '输入必须是已经签名的 APK 文件。' }
if ($PreviousVersionCode -lt 0) { throw '上一版本码不能为负数。' }

if (-not $SdkPath) {
    $SdkPath = $env:ANDROID_HOME
    if (-not $SdkPath) { $SdkPath = $env:ANDROID_SDK_ROOT }
    if (-not $SdkPath) { $SdkPath = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
}
$sdkDirectory = (Resolve-Path -LiteralPath $SdkPath).Path
$buildTools = Get-ChildItem -LiteralPath (Join-Path $sdkDirectory 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending |
    Where-Object {
        (Test-Path -LiteralPath (Join-Path $_.FullName 'aapt.exe')) -and
        (Test-Path -LiteralPath (Join-Path $_.FullName 'apksigner.bat'))
    } | Select-Object -First 1
if (-not $buildTools) { throw '未找到包含 aapt 和 apksigner 的 Android SDK Build Tools。' }
$aaptTool = Join-Path $buildTools.FullName 'aapt.exe'
$signerTool = Join-Path $buildTools.FullName 'apksigner.bat'

# 外部工具的输出只用于提取公开的包信息和证书指纹，不读取任何签名密码。
$packageOutput = @(& $aaptTool dump badging $apkFile.FullName 2>&1)
if ($LASTEXITCODE -ne 0) { throw '无法读取 APK 包信息。' }
$badging = $packageOutput -join "`n"
$packageMatch = [regex]::Match($badging, "(?m)^package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'")
if (-not $packageMatch.Success) { throw 'APK 缺少包名或版本信息。' }
$packageName = $packageMatch.Groups[1].Value
$versionCode = [long]$packageMatch.Groups[2].Value
$versionName = $packageMatch.Groups[3].Value
if ($packageName -ne 'com.shiguang.baby') { throw 'APK 包名不是 com.shiguang.baby。' }
if ($versionName -notmatch '^(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})$') {
    throw '版本名必须是规范的三段数字。'
}
if ($versionCode -le $PreviousVersionCode) { throw 'APK 的版本码必须大于上一正式版本。' }
if ($badging -match '(?m)^application-debuggable') { throw '不能发布可调试的 APK，请使用正式 release 构建。' }
if ($badging -match "versionCodeMajor='[1-9]\d*'") { throw '当前发布工具不支持 versionCodeMajor，请使用项目现有版本码规则。' }
$sdkMatch = [regex]::Match($badging, "(?m)^sdkVersion:'(\d+)'")
if (-not $sdkMatch.Success) { throw '无法读取 APK 最低系统版本。' }
$minimumSdk = [int]$sdkMatch.Groups[1].Value

$signatureOutput = @(& $signerTool verify --verbose --print-certs --min-sdk-version 26 $apkFile.FullName 2>&1)
if ($LASTEXITCODE -ne 0) { throw 'APK 签名校验失败，不能准备发布。' }
$signatureText = $signatureOutput -join "`n"
$certificateMatches = [regex]::Matches($signatureText, '(?m)^Signer #\d+ certificate SHA-256 digest:\s*([a-fA-F0-9]{64})\s*$')
$expectedCertificate = '6af294d26ed111f1ef4762ac1b81547df7eea6dd6e2ce114d85c7d3193aeb445'
if ($certificateMatches.Count -ne 1 -or $certificateMatches[0].Groups[1].Value.ToLowerInvariant() -ne $expectedCertificate) {
    throw 'APK 未使用拾光原正式证书签名，不能作为覆盖升级包发布。'
}

$assetName = "shiguang-v$versionName-release.apk"
$tag = "v$versionName"
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $repositoryRoot "release\$tag" }
$outputPath = [IO.Path]::GetFullPath($OutputDirectory)
if (Test-Path -LiteralPath $outputPath) { throw '输出目录已存在，请选择新的目录，避免覆盖已有发布材料。' }
$releaseNotes = if ($NotesPath) { Get-Content -LiteralPath $NotesPath -Raw -Encoding UTF8 } else {
    '请在发布前填写本版本面向用户的功能变化和修复说明。'
}
if ($NotesPath -and ($releaseNotes.Trim().Length -eq 0 -or $releaseNotes.Length -gt 16000)) {
    throw '更新说明不能为空，且不能超过 16000 个字符。'
}
$size = $apkFile.Length
if ($size -le 0 -or $size -gt 1GB) { throw 'APK 大小超出客户端允许范围。' }
$hash = (Get-FileHash -LiteralPath $apkFile.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
$metadata = [ordered]@{
    schemaVersion = 1
    packageName = $packageName
    versionName = $versionName
    versionCode = $versionCode
    minSdk = $minimumSdk
    assetName = $assetName
    size = $size
    sha256 = $hash
    notes = if ($NotesPath) { $releaseNotes.Trim() } else { '' }
}
if ($PSBoundParameters.ContainsKey('PublishedAt')) {
    $metadata.publishedAt = $PublishedAt.ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ss'Z'")
}
$utf8 = New-Object System.Text.UTF8Encoding($false)
$manifestJson = ($metadata | ConvertTo-Json) + "`n"
if ($utf8.GetByteCount($manifestJson) -gt 65536) { throw '更新清单超过客户端允许的 64 KiB，请缩短更新说明。' }
New-Item -ItemType Directory -Path $outputPath | Out-Null
$copiedApk = Join-Path $outputPath $assetName
Copy-Item -LiteralPath $apkFile.FullName -Destination $copiedApk
if ((Get-FileHash -LiteralPath $copiedApk -Algorithm SHA256).Hash.ToLowerInvariant() -ne $hash) {
    throw '复制后的 APK 摘要发生变化，请勿发布该目录。'
}
[IO.File]::WriteAllText((Join-Path $outputPath 'update.json'), $manifestJson, $utf8)
[IO.File]::WriteAllText((Join-Path $outputPath "$assetName.sha256"), "$hash  $assetName`n", $utf8)
$notes = @"
# 拾光 $tag

$releaseNotes

## 安装信息

- 版本：$versionName，版本码：$versionCode
- 最低 Android API：$minimumSdk
- 安装包：$assetName
- 大小：$size 字节
- SHA-256：$hash
- 使用拾光原正式签名；旧 debug 签名版本不能直接覆盖安装。

## 发布准备检查

- 与安装包一起上传 update.json 和同名 .apk.sha256。
- 全部附件上传后再发布为正式版本，并设为 Latest。
- 对照已分发的正式版本，确认本次版本码严格递增。
"@
[IO.File]::WriteAllText((Join-Path $outputPath '发布说明.md'), $notes, $utf8)
Write-Output "发布材料已生成：$outputPath"
Write-Output "版本 $versionName / $versionCode；签名与文件摘要已核对。"
Write-Output '尚未创建标签、上传附件或发布 Release。'
