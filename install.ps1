# CouchpadVibes Everywhere - Windows server installer
#
# Install or update with one line in PowerShell:
#   irm https://github.com/prisma-focal/CouchpadVibes-Everywhere/releases/latest/download/install.ps1 | iex
#
# What it does (no admin rights needed):
#   - checks for Python 3.8+ (offers to install it with winget if it's missing)
#   - puts the server and the Android app in %LOCALAPPDATA%\Programs\CouchpadVibes
#   - adds Start menu and desktop shortcuts, and an entry in Settings > Apps to uninstall it
#   - starts the server
# Your PIN is kept in %APPDATA%\CouchpadVibes and survives updates.
#
# Testing from a checkout:  powershell -ExecutionPolicy Bypass -File .\install.ps1 -From .
param([string]$From = '')

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$AppName = 'CouchpadVibes Everywhere'
$Version = '1.2'
$Release = 'https://github.com/prisma-focal/CouchpadVibes-Everywhere/releases/latest/download'
$Dir = Join-Path $env:LOCALAPPDATA 'Programs\CouchpadVibes'
$Server = Join-Path $Dir 'CouchpadVibesServer.pyw'
$UninstallKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\CouchpadVibes'

function Say($msg) { Write-Host "  $msg" }
function Step($msg) { Write-Host "`n> $msg" -ForegroundColor Cyan }

function Find-Pythonw {
    $probe = 'import sys, tkinter; assert sys.version_info >= (3, 8); print(sys.executable)'
    $tries = @()
    if (Get-Command py -ErrorAction SilentlyContinue) { $tries += , @('py', '-3') }
    if (Get-Command python -ErrorAction SilentlyContinue) { $tries += , @('python') }
    foreach ($t in $tries) {
        try {
            $cmdArgs = @($t | Select-Object -Skip 1) + @('-c', $probe)
            $out = & $t[0] @cmdArgs 2>$null
            if ($LASTEXITCODE -eq 0 -and $out) {
                $exe = ($out | Select-Object -Last 1).Trim()
                $w = Join-Path (Split-Path $exe) 'pythonw.exe'
                if (Test-Path $w) { return $w }
            }
        } catch { }
    }
    # Freshly installed Python isn't on this window's PATH yet: look in the usual places.
    $found = Get-ChildItem "$env:LOCALAPPDATA\Programs\Python\Python3*\pythonw.exe", "$env:ProgramFiles\Python3*\pythonw.exe" -ErrorAction SilentlyContinue |
        Sort-Object { [int]($_.Directory.Name -replace '\D', '') } -Descending | Select-Object -First 1
    if ($found) { return $found.FullName }
    return $null
}

Write-Host "`n  $AppName - server installer" -ForegroundColor Magenta

# ------------------------------------------------------------------ Python
Step 'Python'
$pythonw = Find-Pythonw
if (-not $pythonw) {
    Say 'The server needs Python 3.8 or newer (free, from python.org).'
    if (Get-Command winget -ErrorAction SilentlyContinue) {
        $answer = Read-Host '  Install Python 3.13 now with winget? [Y/n]'
        if ($answer -eq '' -or $answer -match '^[yY]') {
            winget install --id Python.Python.3.13 --exact --scope user --silent --accept-package-agreements --accept-source-agreements
            $pythonw = Find-Pythonw
        }
    }
    if (-not $pythonw) {
        Write-Host "`n  Please install Python from https://www.python.org/downloads/ and run this installer again." -ForegroundColor Yellow
        return
    }
}
Say "Using $pythonw"

# ------------------------------------------------------------------ files
Step "Installing to $Dir"
# Stop a running server so the new version starts cleanly.
Get-CimInstance Win32_Process -Filter "Name like 'python%'" -ErrorAction SilentlyContinue |
    Where-Object { $_.CommandLine -like '*CouchpadVibesServer.pyw*' } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue; Say 'Stopped the running server.' }
New-Item -ItemType Directory -Force $Dir | Out-Null

function Get-AppFile($name, $required) {
    $dest = Join-Path $Dir $name
    try {
        if ($From) {
            $src = @((Join-Path $From $name), (Join-Path $From "server\$name"), (Join-Path $From "dist\$name")) |
                Where-Object { Test-Path $_ } | Select-Object -First 1
            if (-not $src) { throw "$name not found in $From" }
            Copy-Item $src $dest -Force
        } else {
            Invoke-WebRequest "$Release/$name" -OutFile $dest -UseBasicParsing
        }
        Say "$name ok"
    } catch {
        if ($required) { throw "Couldn't get ${name}: $($_.Exception.Message)" }
        Say "$name skipped (phones can still get the app from the GitHub Releases page)"
    }
}
Get-AppFile 'CouchpadVibesServer.pyw' $true
Get-AppFile 'CouchpadVibes.apk' $false   # served to phones at http://<PC address>:47800

$ico = Join-Path $Dir 'CouchpadVibes.ico'
Start-Process -FilePath $pythonw -ArgumentList "`"$Server`" --write-ico `"$ico`"" -Wait

# ------------------------------------------------------------------ uninstaller
$uninstall = Join-Path $Dir 'uninstall.ps1'
Set-Content -Path $uninstall -Encoding ASCII -Value @'
# Removes CouchpadVibes Everywhere (server). Your PIN in %APPDATA%\CouchpadVibes is left in place.
$ErrorActionPreference = 'SilentlyContinue'
$Dir = Join-Path $env:LOCALAPPDATA 'Programs\CouchpadVibes'
Get-CimInstance Win32_Process -Filter "Name like 'python%'" |
    Where-Object { $_.CommandLine -like "*$Dir*" } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
$run = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$val = (Get-ItemProperty $run -Name CouchpadVibes).CouchpadVibes
if ($val -like "*$Dir*") { Remove-ItemProperty $run -Name CouchpadVibes }
Remove-Item (Join-Path ([Environment]::GetFolderPath('Programs')) 'CouchpadVibes Everywhere.lnk') -Force
Remove-Item (Join-Path ([Environment]::GetFolderPath('Desktop')) 'CouchpadVibes Everywhere.lnk') -Force
Remove-Item 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\CouchpadVibes' -Recurse -Force
Set-Location $env:TEMP
Remove-Item $Dir -Recurse -Force
Write-Host 'CouchpadVibes Everywhere was removed.'
'@

# ------------------------------------------------------------------ shortcuts + Apps entry
Step 'Shortcuts'
$shell = New-Object -ComObject WScript.Shell
foreach ($folder in @([Environment]::GetFolderPath('Programs'), [Environment]::GetFolderPath('Desktop'))) {
    $lnk = $shell.CreateShortcut((Join-Path $folder "$AppName.lnk"))
    $lnk.TargetPath = $pythonw
    $lnk.Arguments = "`"$Server`""
    $lnk.WorkingDirectory = $Dir
    $lnk.IconLocation = "$ico,0"
    $lnk.Description = 'Use your Android phone as a keyboard and touchpad for this PC'
    $lnk.Save()
}
Say 'Start menu and desktop shortcuts added.'

New-Item -Path $UninstallKey -Force | Out-Null
$props = @{
    DisplayName     = $AppName
    DisplayVersion  = $Version
    Publisher       = 'CouchpadVibes'
    DisplayIcon     = $ico
    InstallLocation = $Dir
    URLInfoAbout    = 'https://github.com/prisma-focal/CouchpadVibes-Everywhere'
    UninstallString = "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$uninstall`""
}
foreach ($k in $props.Keys) { Set-ItemProperty -Path $UninstallKey -Name $k -Value $props[$k] }
Set-ItemProperty -Path $UninstallKey -Name NoModify -Value 1 -Type DWord
Set-ItemProperty -Path $UninstallKey -Name NoRepair -Value 1 -Type DWord
Say 'Listed in Settings > Apps (uninstall it from there).'

# ------------------------------------------------------------------ start
Step 'Starting the server'
Start-Process -FilePath $pythonw -ArgumentList "`"$Server`"" -WorkingDirectory $Dir
Write-Host "`n  Done! The server window shows the PIN." -ForegroundColor Green
Write-Host '  Next: click "Allow through firewall" once, then open the CouchpadVibes app on your phone.'
Write-Host '  Tick "Start with Windows" in the server window to have it always ready.'
