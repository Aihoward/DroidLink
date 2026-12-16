param(
    [Parameter(Mandatory=$true)][string]$LogPath,
    [Parameter(Mandatory=$true)][string]$OutputPath
)
$ErrorActionPreference = 'Stop'
# Only numeric bounded handler summaries leave the log; room codes and config are excluded.
$rows = foreach ($line in [IO.File]::ReadLines((Resolve-Path -LiteralPath $LogPath))) {
    if ($line -match 'GHOST_CONTROL_HANDLER_US: (\{"samples":\d+,"p50Us":(?:null|\d+),"p95Us":(?:null|\d+),"p99Us":(?:null|\d+)\})') {
        $sample = $Matches[1] | ConvertFrom-Json
        [pscustomobject]@{
            scope = 'local-control-handler-window'
            samples = $sample.samples
            p50Us = $sample.p50Us
            p95Us = $sample.p95Us
            p99Us = $sample.p99Us
        }
    }
}
if (-not $rows) { throw 'No Ghost handler summaries found; no report written.' }
$rows | Export-Csv -LiteralPath $OutputPath -NoTypeInformation
Write-Output "Exported $(@($rows).Count) window summaries. Overlapping windows are not independent trials."
