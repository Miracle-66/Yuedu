param([string]$Out,[string]$Title="阅读")
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class PW {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L,T,R,B; }
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
}
"@
[PW]::SetProcessDPIAware() | Out-Null
$p = $null
foreach($q in Get-Process){
  try{ if($q.MainWindowTitle.Contains($Title) -and $q.MainWindowHandle -ne [IntPtr]::Zero){ $p=$q; break } }catch{}
}
if(-not $p){ Write-Output 'NO_WINDOW'; exit 1 }
$h=$p.MainWindowHandle
$r=New-Object PW+RECT
[PW]::GetWindowRect($h,[ref]$r) | Out-Null
$w=$r.R-$r.L; $hh=$r.B-$r.T
$bmp=New-Object System.Drawing.Bitmap $w,$hh
$g=[System.Drawing.Graphics]::FromImage($bmp)
$hdc=$g.GetHdc()
$ok=[PW]::PrintWindow($h,$hdc,2)
$g.ReleaseHdc($hdc)
$g.Dispose()
$bmp.Save($Out,[System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
Write-Output ("PrintWindow pid={0} rect={1},{2} {3}x{4} ok={5} -> {6}" -f $p.Id,$r.L,$r.T,$w,$hh,$ok,$Out)
