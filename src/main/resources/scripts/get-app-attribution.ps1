param(
    [string]$ProfileName,
    [string]$StartTimeIso,
    [string]$EndTimeIso
)

try {
    [void][System.Reflection.Assembly]::LoadFrom("C:\Windows\Microsoft.NET\Framework64\v4.0.30319\System.Runtime.WindowsRuntime.dll")
    [void][Windows.Networking.Connectivity.NetworkInformation, Windows.Networking.Connectivity, ContentType = WindowsRuntime]
    $profiles = [Windows.Networking.Connectivity.NetworkInformation]::GetConnectionProfiles()

    $start = [DateTimeOffset]::Parse($StartTimeIso)
    $end = [DateTimeOffset]::Parse($EndTimeIso)
    $states = New-Object Windows.Networking.Connectivity.NetworkUsageStates

    $asTaskMethods = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and $_.GetParameters().Count -eq 1 }
    $genericMethod = $asTaskMethods[0]
    $returnType = [System.Collections.Generic.IReadOnlyList[Windows.Networking.Connectivity.AttributedNetworkUsage]]
    $concreteMethod = $genericMethod.MakeGenericMethod($returnType)

    $targetProfiles = @()
    if ($ProfileName) {
        $targetProfiles = @($profiles | Where-Object { $_.ProfileName -eq $ProfileName })
    } else {
        $targetProfiles = @($profiles)
    }

    $results = @()
    foreach ($p in $targetProfiles) {
        $op = $p.GetAttributedNetworkUsageAsync($start, $end, $states)
        $task = $concreteMethod.Invoke($null, @($op))
        [void]$task.Wait(5000)
        if ($task.Status -eq 'RanToCompletion') {
            foreach ($u in $task.Result) {
                if ($u.BytesReceived -gt 0 -or $u.BytesSent -gt 0) {
                    $results += [PSCustomObject]@{
                        profileName = $p.ProfileName
                        attributionId = $u.AttributionId
                        rxBytes = $u.BytesReceived
                        txBytes = $u.BytesSent
                    }
                }
            }
        }
    }
    $json = $results | ConvertTo-Json -Compress
    if ($json) { Write-Output $json } else { Write-Output "[]" }
} catch {
    Write-Output "[]"
}
