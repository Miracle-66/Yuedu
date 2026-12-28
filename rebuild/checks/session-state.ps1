Add-Type @"
using System;
using System.Runtime.InteropServices;
using System.Text;
public class S {
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
  [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  public struct RECT{public int L,T,R,B;}
}
"@
$logon = @(Get-Process -Name LogonUI -ErrorAction SilentlyContinue).Count
Write-Output "logonui_processes=$logon"
$fg = [S]::GetForegroundWindow()
$sb = New-Object System.Text.StringBuilder 256
[void][S]::GetWindowText($fg, $sb, 256)
$r = New-Object S+RECT
[void][S]::GetWindowRect($fg, [ref]$r)
Write-Output ("foreground hwnd={0} title='{1}' visible={2} rect={3},{4} {5}x{6}" -f $fg, $sb.ToString(), [S]::IsWindowVisible($fg), $r.L, $r.T, ($r.R-$r.L), ($r.B-$r.T))
foreach($p in Get-Process){
  try{
    if($p.MainWindowHandle -ne [IntPtr]::Zero -and $p.MainWindowTitle.Length -gt 0){
      Write-Output ("window pid={0} name={1} title='{2}'" -f $p.Id, $p.ProcessName, $p.MainWindowTitle)
    }
  } catch {}
}
