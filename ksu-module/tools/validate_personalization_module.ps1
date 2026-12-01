param(
    [Parameter(Mandatory = $true)]
    [string]$ZipPath,
    [string]$RomRoot = ""
)

$ErrorActionPreference = "Stop"
$dataRoot = "/data/system/theme_magic/users/0/mibackscreen_18"
$distRoot = Split-Path -Parent $PSScriptRoot
$zipResolved = (Resolve-Path -LiteralPath $ZipPath).Path
$defaultRomRoot = Join-Path $distRoot "rom_assets"
$romResolved = if (-not [string]::IsNullOrWhiteSpace($RomRoot)) {
    (Resolve-Path -LiteralPath $RomRoot).Path
} elseif (Test-Path -LiteralPath $defaultRomRoot -PathType Container) {
    (Resolve-Path -LiteralPath $defaultRomRoot).Path
} else {
    $null
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Require-File {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Required file is missing: $Path"
    }
}

function Read-ZipText {
    param(
        [System.IO.Compression.ZipArchive]$Archive,
        [string]$Name
    )
    $entry = $Archive.GetEntry($Name)
    if ($null -eq $entry) {
        throw "Missing zip entry: $Name"
    }
    $stream = $entry.Open()
    try {
        $reader = [System.IO.StreamReader]::new(
            $stream,
            [System.Text.UTF8Encoding]::new($false, $true),
            $true)
        try {
            return $reader.ReadToEnd()
        } finally {
            $reader.Dispose()
        }
    } finally {
        $stream.Dispose()
    }
}

# 读原始字节：StreamReader 会悄悄吞掉 BOM，查 BOM / CR 必须看字节
function Read-ZipBytes {
    param(
        [System.IO.Compression.ZipArchive]$Archive,
        [string]$Name
    )
    $entry = $Archive.GetEntry($Name)
    if ($null -eq $entry) {
        throw "Missing zip entry: $Name"
    }
    $stream = $entry.Open()
    try {
        $buffer = [System.IO.MemoryStream]::new()
        try {
            $stream.CopyTo($buffer)
            return ,$buffer.ToArray()
        } finally {
            $buffer.Dispose()
        }
    } finally {
        $stream.Dispose()
    }
}

function Assert-NoBomNoCr {
    param(
        [System.IO.Compression.ZipArchive]$Archive,
        [string]$Name
    )
    $bytes = Read-ZipBytes -Archive $Archive -Name $Name
    if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) {
        throw "$Name starts with a UTF-8 BOM"
    }
    if ([System.Array]::IndexOf($bytes, [byte]13) -ge 0) {
        throw "$Name contains CR (CRLF line endings)"
    }
}

function Get-StreamSha256 {
    param([System.IO.Stream]$Stream)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        # Windows PowerShell 5.1 没有 [Convert]::ToHexString，用 BitConverter 兼容
        $bytes = $sha.ComputeHash($Stream)
        return ([System.BitConverter]::ToString($bytes) -replace '-', '')
    } finally {
        $sha.Dispose()
    }
}

function Convert-DataPathToEntry {
    param([string]$Path)
    if (-not $Path.StartsWith("$dataRoot/", [System.StringComparison]::Ordinal)) {
        throw "Unexpected data path: $Path"
    }
    $suffix = $Path.Substring($dataRoot.Length + 1)
    if ($suffix.StartsWith("appcard/")) {
        return "mibackscreen_resources/media/rearscreen/$suffix"
    }
    if ($suffix.StartsWith("precust_theme/theme/.data/")) {
        return "mibackscreen_resources/$suffix"
    }
    throw "Unsupported data path: $Path"
}

$archive = [System.IO.Compression.ZipFile]::OpenRead($zipResolved)
try {
    $names = @($archive.Entries | ForEach-Object FullName)
    $duplicates = @($names | Group-Object | Where-Object Count -gt 1)
    if ($duplicates.Count -gt 0) {
        throw "Duplicate zip entries: $($duplicates.Name -join ', ')"
    }
    if ($names | Where-Object { $_ -match '^(system|product)(/|$)' }) {
        throw "Zip contains a mountable system or product root"
    }

    $required = @(
        "META-INF/com/google/android/update-binary",
        "META-INF/com/google/android/updater-script",
        "module.prop",
        "skip_mount",
        "customize.sh",
        "post-fs-data.sh",
        "service.sh",
        "uninstall.sh",
        "appinfo_utils.sh",
        "appinfo_txn.sh",
        "lib.sh",
        "status.sh",
        "action.sh",
        "logpack.sh",
        "fix-perms.sh",
        "fix-regperm.sh",
        "clear-reareye.sh",
        "fix-aiapp.sh",
        "webroot/index.html",
        "webroot/app.js",
        "webroot/style.css",
        "appcard_appInfo_patch.json",
        "mibackscreen_resources/media/rearscreen/template/normal/rearScreen.json",
        "mibackscreen_resources/media/rearscreen/template/default/rearScreen.json"
    )
    foreach ($name in $required) {
        if ($names -notcontains $name) {
            throw "Required zip entry is missing: $name"
        }
    }

    foreach ($scriptName in @(
        "customize.sh",
        "post-fs-data.sh",
        "service.sh",
        "uninstall.sh",
        "appinfo_utils.sh",
        "appinfo_txn.sh",
        "lib.sh",
        "status.sh",
        "action.sh",
        "logpack.sh",
        "fix-perms.sh",
        "fix-regperm.sh",
        "clear-reareye.sh",
        "fix-aiapp.sh"
    )) {
        Assert-NoBomNoCr -Archive $archive -Name $scriptName
        $text = Read-ZipText -Archive $archive -Name $scriptName
        if (-not $text.StartsWith("#!/system/bin/sh`n")) {
            throw "$scriptName has an invalid shebang or line ending"
        }
        $entry = $archive.GetEntry($scriptName)
        $mode = ($entry.ExternalAttributes -shr 16) -band 0x1FF
        if ($mode -ne 493) {
            throw "$scriptName mode is not 0755 in the zip: $mode"
        }
    }

    # Magisk 安装器：update-binary 必须是官方 module_installer，updater-script 只有 #MAGISK
    foreach ($metaName in @(
        "META-INF/com/google/android/update-binary",
        "META-INF/com/google/android/updater-script"
    )) {
        Assert-NoBomNoCr -Archive $archive -Name $metaName
    }
    $updateBinary = Read-ZipText -Archive $archive -Name "META-INF/com/google/android/update-binary"
    if (-not $updateBinary.StartsWith("#!/sbin/sh`n") -or
            -not $updateBinary.Contains(". /data/adb/magisk/util_functions.sh") -or
            -not $updateBinary.Contains("install_module")) {
        throw "update-binary is not the Magisk module_installer script"
    }
    $updaterScript = Read-ZipText -Archive $archive -Name "META-INF/com/google/android/updater-script"
    if ($updaterScript.Trim() -ne "#MAGISK") {
        throw "updater-script must contain only #MAGISK"
    }

    foreach ($webName in @("webroot/index.html", "webroot/app.js", "webroot/style.css")) {
        Assert-NoBomNoCr -Archive $archive -Name $webName
    }

    # module.prop 带 BOM 时第一行会被解析成 "<BOM>id=..."，管理器认不出模块 id
    Assert-NoBomNoCr -Archive $archive -Name "module.prop"
    $moduleProp = Read-ZipText -Archive $archive -Name "module.prop"
    # version / versionCode 期望值从打包源文件读取（与构建脚本同源），升版本只改 module.prop.
    # id 是模块身份，保持固定断言.
    $sourceModulePropPath = Join-Path (Split-Path -Parent $PSScriptRoot) "packaging\mibackscreen_18_personalization\module.prop"
    Require-File $sourceModulePropPath
    $sourceModuleProp = Get-Content -Raw -Encoding UTF8 -LiteralPath $sourceModulePropPath
    if ($sourceModuleProp -notmatch '(?m)^version=(.+)$') {
        throw "packaging module.prop is missing version"
    }
    $expectedVersion = $Matches[1].Trim()
    if ($sourceModuleProp -notmatch '(?m)^versionCode=(.+)$') {
        throw "packaging module.prop is missing versionCode"
    }
    $expectedVersionCode = $Matches[1].Trim()

    if ($moduleProp -notmatch '(?m)^id=(.+)$') {
        throw "module.prop is missing id"
    }
    if ($Matches[1].Trim() -ne "mibackscreen_18_personalization") {
        throw "module.prop identity is invalid"
    }
    if ($moduleProp -notmatch '(?m)^version=(.+)$') {
        throw "module.prop is missing version"
    }
    if ($Matches[1].Trim() -ne $expectedVersion) {
        throw "module.prop version is invalid: expected $expectedVersion"
    }
    if ($moduleProp -notmatch '(?m)^versionCode=(.+)$') {
        throw "module.prop is missing versionCode"
    }
    if ($Matches[1].Trim() -ne $expectedVersionCode) {
        throw "module.prop versionCode is invalid: expected $expectedVersionCode"
    }

    $normal = Read-ZipText -Archive $archive -Name (
        "mibackscreen_resources/media/rearscreen/template/normal/rearScreen.json") | ConvertFrom-Json
    $default = Read-ZipText -Archive $archive -Name (
        "mibackscreen_resources/media/rearscreen/template/default/rearScreen.json") | ConvertFrom-Json
    if (@($default.products).Count -ne 1 -or $default.products[0].type -ne "ai-mate") {
        throw "Default supplemental template has unexpected categories"
    }

    # normal 补充模板是完整的 18 Pro Max 模板：17 Pro Max 已有的条目保留 /product 路径 (anchor),
    # 其余条目全部指向 data-root，并且资源都在包内 (module item).
    $baselinePath = Join-Path (Split-Path -Parent $PSScriptRoot) "device_popsicle_template\normal\rearScreen.json"
    Require-File $baselinePath
    $baselineIds = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
    foreach ($item in @((Get-Content -Raw -Encoding UTF8 -LiteralPath $baselinePath | ConvertFrom-Json).products |
            ForEach-Object items)) {
        [void]$baselineIds.Add([string]$item.resId)
    }
    if (@($normal.products).Count -eq 0) {
        throw "Normal supplemental template has no categories"
    }
    if (@($normal.products | ForEach-Object type | Group-Object | Where-Object Count -gt 1).Count -gt 0) {
        throw "Normal supplemental template has duplicate category types"
    }

    $themeProperties = @("resPreviewPath", "resLocalPath", "rightPath", "metaPath")
    $referencedEntries = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
    $moduleThemeItems = 0
    $moduleResTypes = @()
    foreach ($category in @($normal.products)) {
        foreach ($item in @($category.items)) {
            $paths = @($themeProperties | ForEach-Object { [string]$item.$_ } |
                Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
            $dataPaths = @($paths | Where-Object { $_.StartsWith("$dataRoot/", [System.StringComparison]::Ordinal) })
            if ($baselineIds.Contains([string]$item.resId)) {
                if ($dataPaths.Count -ne 0) {
                    throw "Baseline item $($item.resId) must keep its ROM paths"
                }
                continue
            }
            if ($paths.Count -eq 0 -or $dataPaths.Count -ne $paths.Count) {
                throw "Module item $($item.resId) in $($category.type) does not point to the data root"
            }
            foreach ($path in $dataPaths) {
                [void]$referencedEntries.Add((Convert-DataPathToEntry -Path $path))
            }
            $moduleThemeItems++
            $moduleResTypes += [string]$item.resType
        }
    }
    foreach ($requiredType in @("ai-mate", "groupPhoto", "phoneCase")) {
        if ($moduleResTypes -notcontains $requiredType) {
            throw "Normal supplemental template provides no $requiredType item"
        }
    }
    foreach ($item in @($default.products | ForEach-Object items)) {
        foreach ($property in $themeProperties) {
            $path = [string]$item.$property
            if (-not [string]::IsNullOrWhiteSpace($path)) {
                [void]$referencedEntries.Add((Convert-DataPathToEntry -Path $path))
            }
        }
    }

    $patch = Read-ZipText -Archive $archive -Name "appcard_appInfo_patch.json" | ConvertFrom-Json
    $preset = Read-ZipText -Archive $archive -Name (
        "mibackscreen_resources/media/rearscreen/appcard/default/rearScreen.json") | ConvertFrom-Json
    if (@($preset.products).Count -ne 4 -or
            @($preset.products | ForEach-Object items).Count -ne 6) {
        throw "App card preset has unexpected categories or items"
    }
    foreach ($item in @($preset.products | ForEach-Object items)) {
        foreach ($property in @("mtzPath", "appIconPath", "previewLightPath", "previewDarkPath")) {
            $path = [string]$item.$property
            if (-not $path.StartsWith("$dataRoot/appcard/", [System.StringComparison]::Ordinal)) {
                throw "App card preset path does not use the module data root: $path"
            }
        }
    }
    $entryFiles = @($names | Where-Object { $_ -match '^appcard_entries/[^/]+\.json$' })
    if (@($patch).Count -ne 6 -or $entryFiles.Count -ne 6) {
        throw "Expected 6 app card entries"
    }
    $ids = @($patch | ForEach-Object resId)
    if (@($ids | Sort-Object -Unique).Count -ne 6) {
        throw "App card IDs are not unique"
    }
    foreach ($item in @($patch)) {
        if ($entryFiles -notcontains ("appcard_entries/{0}.json" -f $item.resId)) {
            throw "Missing individual app card entry: $($item.resId)"
        }
        foreach ($property in @("mtzPath", "appIconPath", "previewLightPath", "previewDarkPath")) {
            [void]$referencedEntries.Add((Convert-DataPathToEntry -Path ([string]$item.$property)))
        }
    }

    foreach ($entryName in $referencedEntries) {
        if ($names -notcontains $entryName) {
            throw "Referenced resource is missing from zip: $entryName"
        }
    }

    $romCompared = 0
    if ($null -ne $romResolved) {
        foreach ($entry in $archive.Entries) {
            $relative = $null
            if ($entry.FullName.StartsWith("mibackscreen_resources/media/rearscreen/appcard/")) {
                if ($entry.FullName -eq "mibackscreen_resources/media/rearscreen/appcard/default/rearScreen.json") {
                    continue
                }
                $relative = "product/media/rearscreen/appcard/" +
                    $entry.FullName.Substring("mibackscreen_resources/media/rearscreen/appcard/".Length)
            } elseif ($entry.FullName.StartsWith("mibackscreen_resources/precust_theme/theme/.data/")) {
                $relative = "product/etc/precust_theme/theme/.data/" +
                    $entry.FullName.Substring("mibackscreen_resources/precust_theme/theme/.data/".Length)
            }
            if ($null -eq $relative) {
                continue
            }
            $romPath = Join-Path $romResolved $relative.Replace('/', '\')
            Require-File -Path $romPath
            $zipStream = $entry.Open()
            try {
                $zipHash = Get-StreamSha256 -Stream $zipStream
            } finally {
                $zipStream.Dispose()
            }
            $romHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $romPath).Hash
            if ($zipHash -ne $romHash) {
                throw "ROM hash mismatch: $($entry.FullName)"
            }
            $romCompared++
        }
    }

    [PSCustomObject]@{
        Zip = $zipResolved
        Entries = $archive.Entries.Count
        AppCards = 6
        ModuleThemeItems = $moduleThemeItems
        ReferencedResources = $referencedEntries.Count
        RomFilesVerified = $romCompared
        Sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $zipResolved).Hash
        Status = "PASS"
    }
} finally {
    $archive.Dispose()
}
