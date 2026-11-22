<#
  Creates the sudoku_online database and the "sudoku" MySQL account (Windows PowerShell).

  Usage (from the project folder):
      $env:SUDOKU_DB_PASSWORD = "choose-a-password"
      powershell -ExecutionPolicy Bypass -File .\scripts\setup-database.ps1     # prompts for the MySQL root password
      powershell -ExecutionPolicy Bypass -File .\scripts\setup-database.ps1 -MySql "C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe"
#>
param(
    [string]$MySql = "mysql",
    [string]$RootUser = "root",
    [string]$HostName = "127.0.0.1",
    [int]$Port = 3306
)

$ErrorActionPreference = "Stop"
if (-not $env:SUDOKU_DB_PASSWORD) {
    Write-Error "Set SUDOKU_DB_PASSWORD first, e.g.  `$env:SUDOKU_DB_PASSWORD = 'choose-a-password'"
}
if ($env:SUDOKU_DB_PASSWORD.Contains("'") -or $env:SUDOKU_DB_PASSWORD.Contains("\")) {
    Write-Error "Please choose a password without quotes or backslashes."
}

$script = Join-Path $PSScriptRoot "..\database\create-database.sql"
$sql = (Get-Content -Raw -Path $script).Replace("__SUDOKU_DB_PASSWORD__", $env:SUDOKU_DB_PASSWORD)
$sql | & $MySql --host=$HostName --port=$Port --user=$RootUser -p
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "Done. Start the server with SUDOKU_DB_PASSWORD set to the same password."
