<#
.SYNOPSIS
Compatibility entry point for the Blender S3DF exporter now shipped by the
standalone blender-s3df library.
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
$exporter = Join-Path $PSScriptRoot "..\blender-s3df\tools\export_blend_to_s3df.ps1"
if (-not (Test-Path -LiteralPath $exporter -PathType Leaf)) {
    throw "Blender S3DF exporter not found: $exporter"
}

& $exporter @PSBoundParameters
