param([string]$Out,[string]$Title="阅读",[string]$Points="")
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class SW {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L,T,R,B; }
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int n);
}
"@
[SW]::SetProcessDPIAware() | Out-Null
$p = $null
foreach($q in Get-Process){
  try{ if($q.MainWindowTitle.Contains($Title) -and $q.MainWindowHandle -ne [IntPtr]::Zero){ $p=$q; break } }catch{}
}
if(-not $p){ Write-Output 'NO_WINDOW'; exit 1 }
$h=$p.MainWindowHandle
[SW]::ShowWindow($h,9) | Out-Null
[SW]::SetForegroundWindow($h) | Out-Null
Start-Sleep -Milliseconds 400
$r=New-Object SW+RECT
[SW]::GetWindowRect($h,[ref]$r) | Out-Null
$w=$r.R-$r.L; $hh=$r.B-$r.T
$bmp=New-Object System.Drawing.Bitmap $w,$hh
$g=[System.Drawing.Graphics]::FromImage($bmp)
$hdc=$g.GetHdc()
$ok=[SW]::PrintWindow($h,$hdc,2)
$g.ReleaseHdc($hdc); $g.Dispose()
$bmp.Save($Out,[System.Drawing.Imaging.ImageFormat]::Png)
Write-Output ("shot pid={0} rect={1},{2} {3}x{4} ok={5} -> {6}" -f $p.Id,$r.L,$r.T,$w,$hh,$ok,$Out)
if($Points -ne ""){
  foreach($pt in $Points.Split(';')){
    $xy=$pt.Split(','); $x=[int]$xy[0]; $y=[int]$xy[1]
    if($x -ge $bmp.Width -or $y -ge $bmp.Height){ Write-Output "$pt OUT_OF_RANGE"; continue }
    $c=$bmp.GetPixel($x,$y)
    Write-Output ("{0} = #{1:X2}{2:X2}{3:X2}" -f $pt,$c.R,$c.G,$c.B)
  }
}
$bmp.Dispose()
