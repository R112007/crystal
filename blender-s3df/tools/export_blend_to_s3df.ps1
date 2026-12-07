<#
.SYNOPSIS
Converts Blender collections into standalone S3DF models without rebuilding
the source .blend file. Run it from the consuming project root.

.EXAMPLE
& '.\blender-s3df\tools\export_blend_to_s3df.ps1'

.EXAMPLE
& '.\blender-s3df\tools\export_blend_to_s3df.ps1' -Blend blender\dreadnought.blend

.EXAMPLE
& '.\blender-s3df\tools\export_blend_to_s3df.ps1' -ListCollections
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string[]]$Blend = @(),

    [Parameter(Position = 1)]
    [string]$Output = "assets\models",

    [string[]]$Collection = @(),

    [ValidateSet("object", "bounds", "world")]
    [string]$OriginMode,

    [string[]]$Origin = @(),

    [switch]$IncludeHidden,

    [switch]$ListCollections,

    [string]$BlenderPath = $env:BLENDER_PATH
)

$ErrorActionPreference = "Stop"
$projectRoot = [IO.Path]::GetFullPath((Get-Location).ProviderPath)
$exporter = Join-Path $PSScriptRoot "export_blend_to_s3df.py"

function Resolve-ProjectPath {
    param([string]$Path)

    if ([IO.Path]::IsPathRooted($Path)) {
        return [IO.Path]::GetFullPath($Path)
    }
    return [IO.Path]::GetFullPath((Join-Path $projectRoot $Path))
}

function Find-Blender {
    if ($BlenderPath) {
        $resolved = Resolve-ProjectPath $BlenderPath
        if (Test-Path -LiteralPath $resolved -PathType Leaf) {
            return $resolved
        }
        throw "Blender executable not found: $resolved"
    }

    $blenderCommand = Get-Command blender.exe -ErrorAction SilentlyContinue
    if ($blenderCommand) {
        return $blenderCommand.Source
    }

    $installRoot = Join-Path $env:ProgramFiles "Blender Foundation"
    if (Test-Path -LiteralPath $installRoot -PathType Container) {
        $candidates = Get-ChildItem -LiteralPath $installRoot -Filter blender.exe `
            -File -Recurse -ErrorAction SilentlyContinue
        if ($candidates) {
            return ($candidates |
                Sort-Object FullName -Descending |
                Select-Object -First 1).FullName
        }
    }

    throw "Blender was not found. Install Blender or pass -BlenderPath 'C:\path\to\blender.exe'."
}

if (-not (Test-Path -LiteralPath $exporter -PathType Leaf)) {
    throw "S3DF exporter not found: $exporter"
}

$blender = Find-Blender
$arguments = @(
    "--background",
    "--python-exit-code", "1",
    "--python", $exporter,
    "--",
    "--output", (Resolve-ProjectPath $Output)
)

foreach ($path in $Blend) {
    $arguments += @("--blend", (Resolve-ProjectPath $path))
}
foreach ($name in $Collection) {
    $arguments += @("--collection", $name)
}
if ($OriginMode) {
    $arguments += @("--origin-mode", $OriginMode)
}
foreach ($value in $Origin) {
    $arguments += @("--origin", $value)
}
if ($IncludeHidden) {
    $arguments += "--include-hidden"
}
if ($ListCollections) {
    $arguments += "--list-collections"
}

Push-Location $projectRoot
try {
    & $blender @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Blender S3DF export failed with exit code $LASTEXITCODE."
    }
}
finally {
    Pop-Location
}
