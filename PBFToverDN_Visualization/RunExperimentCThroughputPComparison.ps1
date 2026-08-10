param(
    [string]$Java = "java",
    [string]$Classpath = "",
    [string]$OutputRoot = "",
    [int]$HeapMegabytes = 30000,
    [int]$StartP = 1,
    [int]$EndP = 10,
    [string]$OutputSuffix = "Base100MemoryOptimized",
    [int]$LoadStepTenths = 5,
    [int]$CycleInterval = 20,
    [ValidateSet("ISSHotStuff", "OLGRBFT")]
    [string[]]$Protocols = @("ISSHotStuff", "OLGRBFT"),
    [switch]$SkipCompleted
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($Classpath)) {
    $Classpath = Join-Path $repoRoot "simulator\build\install\simulator\lib\*"
}
if ([string]::IsNullOrWhiteSpace($OutputRoot)) {
    $OutputRoot = Join-Path $PSScriptRoot "output"
}

function Assert-ExperimentCResult {
    param(
        [string]$Directory,
        [string]$Protocol,
        [int]$P
    )

    $summaryPath = Join-Path $Directory "ExperimentCThroughputSummary1.txt"
    $staticPath = Join-Path $Directory "static1.json"
    if (!(Test-Path -LiteralPath $summaryPath) -or !(Test-Path -LiteralPath $staticPath)) {
        throw "Missing ExperimentC result files in $Directory"
    }
    $summary = @{}
    Get-Content -LiteralPath $summaryPath | ForEach-Object {
        if ($_ -match "^([^:]+):\s*(.*)$") {
            $summary[$Matches[1]] = $Matches[2]
        }
    }
    $setting = (Get-Content -LiteralPath $staticPath -Raw | ConvertFrom-Json).NetProtocolSetting[0]
    $expectedStop = "STOP_BY_FULL_BLOCK_QC_COUNT_10"
    if ($summary["ExperimentC StopReason"] -ne $expectedStop -or [int]$summary["FullBlockQcCount"] -ne 10) {
        throw "ExperimentC did not reach the required QC stop condition in $Directory"
    }
    if ($setting.EXPERIMENT_C_BASE_TOTAL_TX_PER_SEC -ne 100.0 -or
        $setting.EXPERIMENT_C_BASE_RATE_PER_FLOW_BEFORE_SCALE -ne 0.05 -or
        $setting.EXPERIMENT_C_LOAD_STEP_TENTHS -ne $LoadStepTenths -or
        $setting.EXPERIMENT_C_CYCLE_INTERVAL -ne $CycleInterval -or
        $setting.ENABLE_BFT_STOP_BY_TIME -or $setting.ENABLE_BFT_STOP_BY_HEIGHT -or
        !$setting.ENABLE_BFT_STOP_BY_FULL_BLOCK_QC_COUNT) {
        throw "ExperimentC Base100/stop configuration mismatch in $Directory"
    }
    $multiplier = [double]($summary["FinalLoadMultiplierXBase"] -replace "XBase$", "")
    if ([math]::Abs(([double]$summary["FinalRateScale"]) - 20.0 * $multiplier) -gt 1e-9 -or
        [math]::Abs(([double]$summary["FinalUniformRatePerFlowTxPerSec"]) - $multiplier) -gt 1e-9) {
        throw "ExperimentC final rate fields are inconsistent in $Directory"
    }
    if ($Protocol -eq "ISSHotStuff") {
        if ($setting.ISS_PARALLEL_LEADER_COUNT -ne $P -or $setting.ISS_SEGMENT_SIZE -ne 1) {
            throw "ISS P/S mismatch in $Directory"
        }
    } else {
        if ($setting.OLGR_PARALLEL_LEADER_COUNT -ne $P -or $setting.OLGR_MODE -ne "NORMAL" -or
            $setting.OLGR_DYNAMIC_MEMBERSHIP_ENABLED) {
            throw "OLGR fixed NORMAL P mismatch in $Directory"
        }
    }
}

function Invoke-ExperimentC {
    param(
        [string]$Protocol,
        [int]$P,
        [string]$Directory,
        [string[]]$ProtocolArgs
    )

    if (Test-Path -LiteralPath $Directory) {
        $items = @(Get-ChildItem -LiteralPath $Directory -Force)
        if ($items.Count -gt 0) {
            if ($SkipCompleted) {
                Assert-ExperimentCResult -Directory $Directory -Protocol $Protocol -P $P
                Write-Host "[$(Get-Date -Format s)] Reusing completed $Protocol P=$P -> $Directory"
                return
            }
            throw "Refusing to overwrite existing experiment output: $Directory"
        }
    }
    New-Item -ItemType Directory -Path $Directory -Force | Out-Null
    $stdoutPath = Join-Path $Directory "ExperimentCProcess.stdout.txt"
    $stderrPath = Join-Path $Directory "ExperimentCProcess.stderr.txt"
    $arguments = @(
        "-Xms1024m",
        "-Xmx$($HeapMegabytes)m",
        "-Dfile.encoding=UTF-8",
        "-Dtsn.study.experimentProfile=C",
        "-Dtsn.study.experimentCLoadStepTenths=$LoadStepTenths",
        "-Dtsn.study.experimentCCycleInterval=$CycleInterval",
        "-Dtsn.study.blockConsensusMode=BEST_EFFORT_WAIT",
        "-Dtsn.study.seed=20260706",
        "-Dtsn.study.runTag=$([IO.Path]::GetFileName($Directory))",
        "-Dtsn.study.outputDir=$Directory"
    ) + $ProtocolArgs + @("-cp", $Classpath, "TSNBlock.simulator.Main")

    Write-Host "[$(Get-Date -Format s)] Starting $Protocol P=$P -> $Directory"
    & $Java @arguments 1> $stdoutPath 2> $stderrPath
    if ($LASTEXITCODE -ne 0) {
        throw "$Protocol P=$P failed with exit code $LASTEXITCODE. See $stderrPath"
    }
    Assert-ExperimentCResult -Directory $Directory -Protocol $Protocol -P $P
    Write-Host "[$(Get-Date -Format s)] Completed $Protocol P=$P"
}

if ($StartP -lt 1 -or $StartP -gt 10 -or $EndP -lt $StartP -or $EndP -gt 10) {
    throw "P range must satisfy 1 <= StartP <= EndP <= 10; current=$StartP..$EndP"
}
if ([string]::IsNullOrWhiteSpace($OutputSuffix)) {
    throw "OutputSuffix must not be empty."
}
if ($LoadStepTenths -le 0) {
    throw "LoadStepTenths must be positive."
}
if ($CycleInterval -le 0) {
    throw "CycleInterval must be positive."
}
if ($Protocols.Count -eq 0) {
    throw "Protocols must contain at least one protocol."
}

for ($p = $StartP; $p -le $EndP; $p++) {
    if ($Protocols -contains "ISSHotStuff") {
        Invoke-ExperimentC -Protocol "ISSHotStuff" -P $p `
            -Directory (Join-Path $OutputRoot "ISSHotStuffP${p}S1ExperimentCThroughput$OutputSuffix") `
            -ProtocolArgs @(
                "-Dtsn.study.protocol=ISSHotStuff",
                "-Dtsn.study.issParallelLeaders=$p",
                "-Dtsn.study.issSegmentSize=1",
                "-Dtsn.study.issCommitBlocksEpoch=false"
            )
    }
    if ($Protocols -contains "OLGRBFT") {
        Invoke-ExperimentC -Protocol "OLGRBFT" -P $p `
            -Directory (Join-Path $OutputRoot "OLGRBFTNormalP${p}NoDynamicExperimentCThroughput$OutputSuffix") `
            -ProtocolArgs @(
                "-Dtsn.study.protocol=OLGRBFT",
                "-Dtsn.study.olgrParallelLeaders=$p",
                "-Dtsn.study.olgrMode=NORMAL",
                "-Dtsn.study.olgrDynamicMembershipEnabled=false"
            )
    }
}
