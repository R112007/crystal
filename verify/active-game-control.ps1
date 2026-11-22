param(
    [ValidateSet("capture", "click", "drag", "scroll", "key")]
    [Parameter(Mandatory = $true)]
    [string] $Action,

    [Parameter(Mandatory = $true)]
    [string] $OutputPath,

    [int] $X = 0,
    [int] $Y = 0,
    [int] $EndX = 0,
    [int] $EndY = 0,
    [int] $VirtualKey = 0,
    [int] $Count = 1
)

$nativeSource = @'
using System;
using System.Runtime.InteropServices;

public static class ActiveGameControlNative
{
    [StructLayout(LayoutKind.Sequential)]
    public struct RECT
    {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct POINT
    {
        public int X;
        public int Y;
    }

    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool SetProcessDPIAware();

    [DllImport("user32.dll")]
    public static extern bool GetWindowRect(IntPtr hwnd, out RECT rect);

    [DllImport("user32.dll")]
    public static extern bool ShowWindow(IntPtr hwnd, int command);

    [DllImport("user32.dll")]
    public static extern bool SetForegroundWindow(IntPtr hwnd);

    [DllImport("user32.dll")]
    public static extern IntPtr GetForegroundWindow();

    [DllImport("user32.dll")]
    public static extern bool SetCursorPos(int x, int y);

    [DllImport("user32.dll")]
    public static extern bool GetCursorPos(out POINT point);

    [DllImport("user32.dll")]
    public static extern void mouse_event(
        uint flags, uint dx, uint dy, uint data, UIntPtr extraInfo);

    [DllImport("user32.dll")]
    public static extern void keybd_event(
        byte virtualKey, byte scanCode, uint flags, UIntPtr extraInfo);

    [DllImport("user32.dll", SetLastError = true)]
    public static extern bool PrintWindow(IntPtr hwnd, IntPtr hdc, uint flags);
}
'@

if (-not ("ActiveGameControlNative" -as [type])) {
    Add-Type -TypeDefinition $nativeSource
}

[ActiveGameControlNative]::SetProcessDPIAware() | Out-Null

$game = Get-Process |
    Where-Object {
        $_.MainWindowHandle -ne 0 -and
        ($_.ProcessName -eq "Mindustry" -or $_.MainWindowTitle -match "Mindustry")
    } |
    Select-Object -First 1
if ($null -eq $game) {
    throw "Mindustry window was not found."
}

$window = [IntPtr] $game.MainWindowHandle
[ActiveGameControlNative]::ShowWindow($window, 9) | Out-Null
[ActiveGameControlNative]::SetForegroundWindow($window) | Out-Null
Start-Sleep -Milliseconds 250

switch ($Action) {
    "capture" {
        Add-Type -AssemblyName System.Drawing
        $rect = [ActiveGameControlNative+RECT]::new()
        if (-not [ActiveGameControlNative]::GetWindowRect($window, [ref]$rect)) {
            throw "GetWindowRect failed."
        }
        $width = $rect.Right - $rect.Left
        $height = $rect.Bottom - $rect.Top
        $bitmap = [System.Drawing.Bitmap]::new($width, $height)
        $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
        $hdc = $graphics.GetHdc()
        try {
            [ActiveGameControlNative]::PrintWindow($window, $hdc, 2) | Out-Null
        }
        finally {
            $graphics.ReleaseHdc($hdc)
            $graphics.Dispose()
        }
        $bitmap.Save($OutputPath, [System.Drawing.Imaging.ImageFormat]::Png)
        $bitmap.Dispose()
    }
    "click" {
        for ($i = 0; $i -lt $Count; $i++) {
            [ActiveGameControlNative]::SetCursorPos($X, $Y) | Out-Null
            Start-Sleep -Milliseconds 50
            [ActiveGameControlNative]::mouse_event(
                0x0002, 0, 0, 0, [UIntPtr]::Zero)
            Start-Sleep -Milliseconds 80
            [ActiveGameControlNative]::mouse_event(
                0x0004, 0, 0, 0, [UIntPtr]::Zero)
            if ($i + 1 -lt $Count) {
                Start-Sleep -Milliseconds 180
            }
        }
    }
    "drag" {
        [ActiveGameControlNative]::SetCursorPos($X, $Y) | Out-Null
        [ActiveGameControlNative]::mouse_event(
            0x0002, 0, 0, 0, [UIntPtr]::Zero)
        for ($step = 1; $step -le 16; $step++) {
            $nextX = $X + [int](($EndX - $X) * ($step / 16.0))
            $nextY = $Y + [int](($EndY - $Y) * ($step / 16.0))
            [ActiveGameControlNative]::SetCursorPos($nextX, $nextY) | Out-Null
            Start-Sleep -Milliseconds 30
        }
        [ActiveGameControlNative]::mouse_event(
            0x0004, 0, 0, 0, [UIntPtr]::Zero)
    }
    "scroll" {
        [ActiveGameControlNative]::SetCursorPos($X, $Y) | Out-Null
        for ($i = 0; $i -lt [Math]::Abs($Count); $i++) {
            $delta = if ($Count -gt 0) { 120 } else { -120 }
            $wheelData = [uint32]([int64]$delta -band 4294967295)
            [ActiveGameControlNative]::mouse_event(
                0x0800, 0, 0, $wheelData, [UIntPtr]::Zero)
            Start-Sleep -Milliseconds 60
        }
    }
    "key" {
        for ($i = 0; $i -lt $Count; $i++) {
            [ActiveGameControlNative]::keybd_event(
                [byte]$VirtualKey, 0, 0, [UIntPtr]::Zero)
            [ActiveGameControlNative]::keybd_event(
                [byte]$VirtualKey, 0, 2, [UIntPtr]::Zero)
            if ($i + 1 -lt $Count) {
                Start-Sleep -Milliseconds 180
            }
        }
    }
}

Start-Sleep -Milliseconds 250
$rect = [ActiveGameControlNative+RECT]::new()
[ActiveGameControlNative]::GetWindowRect($window, [ref]$rect) | Out-Null
$cursor = [ActiveGameControlNative+POINT]::new()
$cursorOk = [ActiveGameControlNative]::GetCursorPos([ref]$cursor)
$foreground = [ActiveGameControlNative]::GetForegroundWindow()
Set-Content -LiteralPath ($OutputPath + ".log") -Value (
    "pid=$($game.Id) window=$window rect=$($rect.Left),$($rect.Top)," +
    "$($rect.Right),$($rect.Bottom) action=$Action x=$X y=$Y " +
    "end=$EndX,$EndY key=$VirtualKey count=$Count " +
    "cursorOk=$cursorOk cursor=$($cursor.X),$($cursor.Y) " +
    "foreground=$foreground")
