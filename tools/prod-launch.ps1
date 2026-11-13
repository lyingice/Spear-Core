param(
    [Parameter(Mandatory = $true)][string]$Instance,
    [string]$Java = "C:\Program Files\Java\jdk-17.0.19\bin\java.exe",
    [int]$MemMb = 4096,
    [string]$McRoot = "D:\mc\.minecraft",
    [switch]$Background
)

# 正式环境（非 dev）启动器：按 versions/<实例>/<实例>.json 组装命令行
# 用法：
#   .\tools\prod-launch.ps1 -Instance "1.20.1-模组测试"
#   .\tools\prod-launch.ps1 -Instance "1.21.1-模组测试" -Java "D:\mc\bin\java.exe" -MemMb 6144

$ErrorActionPreference = "Stop"

$verDir  = Join-Path $McRoot "versions\$Instance"
$verJson = Join-Path $verDir "$Instance.json"
if (-not (Test-Path $verJson)) { throw "找不到版本 JSON：$verJson" }
if (-not (Test-Path $Java))    { throw "找不到 Java：$Java" }

$json = Get-Content $verJson -Raw | ConvertFrom-Json
Write-Host "[prod-launch] 实例: $Instance"
Write-Host "[prod-launch] 主类: $($json.mainClass)"
Write-Host "[prod-launch] 库数量: $($json.libraries.Count)"

$libRoot = Join-Path $McRoot "libraries"
$classpath = New-Object System.Collections.Generic.List[string]
$natives   = New-Object System.Collections.Generic.List[string]

function Resolve-LibPath($lib) {
    if ($lib.downloads -and $lib.downloads.artifact -and $lib.downloads.artifact.path) {
        $rel = $lib.downloads.artifact.path
        # 有的启动器写的是相对 .minecraft 的路径（含 libraries/），有的只写 group 路径
        if ($rel -match "^libraries[\\/]") { return (Join-Path $McRoot $rel) }
        return (Join-Path (Join-Path $McRoot "libraries") $rel)
    }
    return $null
}

foreach ($lib in $json.libraries) {
    # 只处理 Windows/x64 适用的库
    $ok = $true
    if ($lib.rules) {
        $ok = $false
        foreach ($r in $lib.rules) {
            $osMatch = (-not $r.os) -or ($r.os.name -eq "windows") -or ($r.os.arch -eq "x86_64")
            if ($r.action -eq "allow" -and $osMatch) { $ok = $true }
            if ($r.action -eq "disallow" -and $osMatch) { $ok = $false }
        }
    }
    if (-not $ok) { continue }

    $p = Resolve-LibPath $lib
    if (-not $p) { continue }
    if (-not (Test-Path $p)) { Write-Host "[prod-launch] 缺失库: $p"; continue }

    if ($lib.name -match "natives-windows") {
        $natives.Add($p) | Out-Null
    } else {
        $classpath.Add($p) | Out-Null
    }
}

# 客户端主 jar
$clientJar = Join-Path $verDir "$Instance.jar"
if (-not (Test-Path $clientJar)) {
    # 有些实例把主 jar 放在父版本目录，退而求其次找 versions/<实例>/ 下任一 jar
    $cand = Get-ChildItem $verDir -Filter *.jar -EA SilentlyContinue | Select-Object -First 1
    if ($cand) { $clientJar = $cand.FullName }
}
if (Test-Path $clientJar) { $classpath.Add($clientJar) | Out-Null }
else { Write-Host "[prod-launch] 警告：没找到客户端主 jar" }

# 解压 natives
$nativeDir = Join-Path $verDir "natives"
if (-not (Test-Path $nativeDir)) { New-Item -ItemType Directory -Force $nativeDir | Out-Null }
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($n in $natives) {
    try {
        $z = [System.IO.Compression.ZipFile]::OpenRead($n)
        foreach ($e in $z.Entries) {
            if ($e.FullName -match "\.(dll|so|dylib)$") {
                $dest = Join-Path $nativeDir (Split-Path $e.FullName -Leaf)
                if (-not (Test-Path $dest)) {
                    [System.IO.Compression.ZipFileExtensions]::ExtractToFile($e, $dest, $true)
                }
            }
        }
        $z.Dispose()
    } catch { Write-Host "[prod-launch] 解压 natives 失败: $n" }
}

$cp = ($classpath -join ";")
$libDir = $libRoot
$assetIndex = $json.assetIndex.id
if (-not $assetIndex) { $assetIndex = $json.assets }

$vars = @{
    "natives_directory"         = $nativeDir
    "launcher_name"             = "prod-launch"
    "launcher_version"          = "1.0"
    "classpath"                 = $cp
    "classpath_separator"       = ";"
    "library_directory"         = $libDir
    "version_name"              = $Instance
    "version_type"              = "release"
    "game_directory"            = $verDir
    "assets_root"               = (Join-Path $McRoot "assets")
    "assets_index_name"         = $assetIndex
    "auth_player_name"          = "Dev"
    "auth_uuid"                 = "00000000000000000000000000000001"
    "auth_access_token"         = "0"
    "auth_session"              = "0"
    "user_type"                 = "legacy"
    "user_properties"           = "{}"
}

function Expand-Arg($a) {
    if ($a -isnot [string]) {
        # 带 rules 的条目：按 Windows 判定后取 value
        $ok = $false
        foreach ($r in $a.rules) {
            $osMatch = (-not $r.os) -or ($r.os.name -eq "windows")
            if ($r.action -eq "allow" -and $osMatch) { $ok = $true }
            if ($r.action -eq "disallow" -and $osMatch) { $ok = $false }
        }
        if (-not $ok) { return @() }
        return @($a.value | ForEach-Object { Expand-Arg $_ })
    }
    $s = $a
    foreach ($k in $vars.Keys) { $s = $s.Replace(('${' + $k + '}'), [string]$vars[$k]) }
    return @($s)
}

$argList = New-Object System.Collections.Generic.List[string]
$argList.Add("-Xmx${MemMb}M") | Out-Null
$argList.Add("-Xms512M") | Out-Null
foreach ($a in $json.arguments.jvm) { foreach ($x in (Expand-Arg $a)) { if ($x) { $argList.Add($x) | Out-Null } } }
$argList.Add($json.mainClass) | Out-Null
foreach ($a in $json.arguments.game) { foreach ($x in (Expand-Arg $a)) { if ($x) { $argList.Add($x) | Out-Null } } }

Write-Host "[prod-launch] 参数条数: $($argList.Count)"
Write-Host "[prod-launch] 启动中…（日志在 $verDir\logs\latest.log）"

if ($Background) {
    $p = Start-Process -FilePath $Java -ArgumentList $argList -WorkingDirectory $verDir -PassThru
    Write-Host "[prod-launch] PID = $($p.Id)"
    $p.Id
} else {
    & $Java @argList
}