Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class D {
  [DllImport("user32.dll")] public static extern IntPtr GetDC(IntPtr h);
  [DllImport("gdi32.dll")] public static extern int GetDeviceCaps(IntPtr dc, int idx);
  public static int Caps(int idx){
    IntPtr dc=GetDC(IntPtr.Zero);
    int v=GetDeviceCaps(dc,idx);
    return v;
  }
}
"@
foreach($s in [System.Windows.Forms.Screen]::AllScreens){
  Write-Output ("screen bounds={0}x{1} at {2},{3} work={4}x{5}" -f $s.Bounds.Width,$s.Bounds.Height,$s.Bounds.X,$s.Bounds.Y,$s.WorkingArea.Width,$s.WorkingArea.Height)
}
Write-Output ("dpi={0}" -f [D]::Caps(88))
