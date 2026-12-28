# Tests the Windows app and builds dist\kjv-bible-windows-setup.exe and dist\kjv-bible-windows-portable.zip on this computer.
# Needs the .NET 10 SDK and Inno Setup 6. Opens the app for about a minute to photograph every page (into dist\windows-shots),
# with its own data folder, so an installed copy and its notes are left alone.
# Usage: powershell -ExecutionPolicy Bypass -File windows\build.ps1 [-SkipPictures]
param([switch]$SkipPictures)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
function Check($what) { if ($LASTEXITCODE) { throw "$what failed." } }

$iscc = @("${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe", "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe", "$env:ProgramFiles\Inno Setup 6\ISCC.exe") |
    Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $iscc) { throw 'Inno Setup 6 is missing. Install it with: winget install JRSoftware.InnoSetup' }

# An SDK installed for one user isn't always on the PATH.
$dotnet = @("$env:USERPROFILE\.dotnet\dotnet.exe", 'dotnet') | Where-Object { (Get-Command $_ -ErrorAction SilentlyContinue) -and (& $_ --list-sdks | Select-String '^10\.') } | Select-Object -First 1
if (-not $dotnet) { throw 'The .NET 10 SDK is missing. Install it with: winget install Microsoft.DotNet.SDK.10' }

& $dotnet test windows/KjvBible.Tests -c Release; Check 'The tests'
if (Test-Path dist/app) { Remove-Item dist/app -Recurse -Force }
& $dotnet publish windows/KjvBible -c Release -o dist/app -p:DebugType=none; Check 'The build'
# The recordings, made by tools/pack_audio.py. They are too big for the repository; without them the app has no voices.
if ($env:KJV_AUDIO) { Copy-Item "$env:KJV_AUDIO\audio" dist/app/audio -Recurse } else { Write-Warning 'KJV_AUDIO is not set: this build has no recordings.' }

if (-not $SkipPictures) {
    $shots = "$PWD\dist\windows-shots"
    $data = Join-Path ([IO.Path]::GetTempPath()) "kjv-selftest-$PID"
    New-Item -ItemType Directory -Force $shots, $data | Out-Null
    Remove-Item "$shots\*" -Force
    $env:KJV_SELFTEST = $shots
    $env:KJV_DATA = $data
    $audio = $env:KJV_AUDIO; $env:KJV_AUDIO = $null
    try {
        $app = Start-Process "dist\app\KJV Bible.exe" -PassThru
        $null = $app.Handle  # without this, Windows PowerShell loses the exit code
        if (-not $app.WaitForExit(600000)) { $app.Kill(); throw 'The app did not finish its self test.' }
        Get-Content "$shots\report.txt" -ErrorAction SilentlyContinue
        if ($app.ExitCode) { throw "The self test ended with code $($app.ExitCode)." }
    } finally {
        Remove-Item Env:KJV_SELFTEST, Env:KJV_DATA
        $env:KJV_AUDIO = $audio
        Remove-Item $data -Recurse -Force -ErrorAction SilentlyContinue
    }
}

$version = ([xml](Get-Content windows/KjvBible/KjvBible.csproj)).Project.PropertyGroup.Version | Where-Object { $_ }
& $iscc /Qp "/DSource=$PWD\dist\app" "/DVersion=$version" "/O$PWD\dist" windows\installer\kjv-bible.iss; Check 'The installer'
# The zip holds one folder named after the app.
$folder = "$PWD\dist\KJV Bible"
if (Test-Path $folder) { Remove-Item $folder -Recurse -Force }
Move-Item dist/app $folder
$zip = "$PWD\dist\kjv-bible-windows-portable.zip"
if (Test-Path $zip) { Remove-Item $zip }
# Windows' own tar, because Windows PowerShell writes zip files with backslashes in the paths, which some programs can't unpack.
& "$env:SystemRoot\System32\tar.exe" -a -c -f $zip -C dist 'KJV Bible'; Check 'The zip'
Get-FileHash dist\kjv-bible-windows-setup.exe, $zip | Format-Table Hash, @{ n = 'MB'; e = { [math]::Round((Get-Item $_.Path).Length / 1MB, 1) } }, Path -AutoSize
