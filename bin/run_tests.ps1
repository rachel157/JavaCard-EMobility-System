$ErrorActionPreference = "Stop"
Set-Location (Split-Path -Parent $PSScriptRoot)
ant test
