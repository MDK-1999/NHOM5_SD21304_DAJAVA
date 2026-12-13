param(
    [string]$SqlInstance = 'tcp:127.0.0.1,1433',
    [string]$Login = 'quanly',
    [string]$Name = 'FPOLY Coffee',
    [Security.SecureString]$Password
)

$ErrorActionPreference = 'Stop'
if ($Login -cnotmatch '^[a-z0-9._-]{3,64}$' -or !$Name.Trim() -or $Name.Length -gt 100) {
    throw 'Invalid login or display name.'
}
if (!$Password) { $Password = Read-Host 'Manager password (at least 8 characters)' -AsSecureString }
if ($Password.Length -lt 8 -or $Password.Length -gt 128) { throw 'Password must have 8 to 128 characters.' }

$plain = [Net.NetworkCredential]::new('', $Password).Password.Trim()
if ($plain.Length -lt 8) { throw 'Password must have at least 8 non-padding characters.' }
$salt = New-Object byte[] 16
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($salt) } finally { $rng.Dispose() }
$kdf = [Security.Cryptography.Rfc2898DeriveBytes]::new(
    $plain, $salt, 600000, [Security.Cryptography.HashAlgorithmName]::SHA256)
try {
    $hash = [Convert]::ToBase64String($salt) + ':' + [Convert]::ToBase64String($kdf.GetBytes(32))
} finally { $kdf.Dispose(); $plain = $null }

$builder = New-Object System.Data.SqlClient.SqlConnectionStringBuilder
$builder['Data Source'] = $SqlInstance
$builder['Initial Catalog'] = 'CaPheFPOLY'
$builder['Integrated Security'] = $true
$builder['Connect Timeout'] = 5
$connection = [Data.SqlClient.SqlConnection]::new($builder.ConnectionString)
try {
    $connection.Open()
    $command = $connection.CreateCommand()
    try {
        $command.CommandText = "INSERT dbo.users (login,name,password_hash,role) VALUES (@login,@name,@hash,'manager');"
        $command.Parameters.Add('@login',[Data.SqlDbType]::VarChar,64).Value = $Login
        $command.Parameters.Add('@name',[Data.SqlDbType]::NVarChar,100).Value = $Name.Trim()
        $command.Parameters.Add('@hash',[Data.SqlDbType]::VarChar,200).Value = $hash
        [void]$command.ExecuteNonQuery()
        Write-Output "Created manager: $Login"
    } finally { $command.Dispose() }
} finally { $connection.Dispose() }
