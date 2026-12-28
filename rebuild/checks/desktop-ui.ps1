param([string]$Action="rect",[int]$X=0,[int]$Y=0,[string]$Text="",[string]$Title="Yuedu")
Add-Type @"
using System;
using System.Runtime.InteropServices;
using System.Text;
public static class W {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h,int n);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h,out RECT r);
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h,out RECT r);
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr h,ref POINT p);
  public struct POINT{public int X,Y;}
  public static POINT Origin(IntPtr h){POINT p=new POINT();ClientToScreen(h,ref p);return p;}
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x,int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f,uint dx,uint dy,uint d,UIntPtr e);
  [DllImport("user32.dll")] public static extern void keybd_event(byte vk,byte scan,uint flags,UIntPtr e);
  [DllImport("user32.dll")] public static extern bool SetClipboardData(uint fmt,IntPtr h);
  [DllImport("user32.dll")] public static extern bool OpenClipboard(IntPtr h);
  [DllImport("user32.dll")] public static extern bool EmptyClipboard();
  [DllImport("user32.dll")] public static extern bool CloseClipboard();
  [DllImport("kernel32.dll")] public static extern IntPtr GlobalAlloc(uint f,UIntPtr n);
  [DllImport("kernel32.dll")] public static extern IntPtr GlobalLock(IntPtr h);
  [DllImport("kernel32.dll")] public static extern bool GlobalUnlock(IntPtr h);
  public struct RECT{public int L,T,R,B;}
  public static void Paste(string s){
    OpenClipboard(IntPtr.Zero); EmptyClipboard();
    byte[] b=Encoding.Unicode.GetBytes(s+"\0");
    IntPtr h=GlobalAlloc(0x42,(UIntPtr)(uint)b.Length); IntPtr p=GlobalLock(h);
    Marshal.Copy(b,0,p,b.Length); GlobalUnlock(h);
    SetClipboardData(13,h); CloseClipboard();
    keybd_event(0x11,0,0,UIntPtr.Zero); keybd_event(0x56,0,0,UIntPtr.Zero);
    keybd_event(0x56,0,2,UIntPtr.Zero); keybd_event(0x11,0,2,UIntPtr.Zero);
  }
  public static void Click(int x,int y){
    SetCursorPos(x,y); System.Threading.Thread.Sleep(120);
    mouse_event(2,0,0,0,UIntPtr.Zero); System.Threading.Thread.Sleep(60); mouse_event(4,0,0,0,UIntPtr.Zero);
  }
  public static void Wheel(int delta,int x,int y){ SetCursorPos(x,y); System.Threading.Thread.Sleep(80); mouse_event(0x0800,0,0,unchecked((uint)delta),UIntPtr.Zero); }
  public static void Key(byte vk){ keybd_event(vk,0,0,UIntPtr.Zero); System.Threading.Thread.Sleep(40); keybd_event(vk,0,2,UIntPtr.Zero); }
  public static IntPtr Find(string title){
    foreach(var p in System.Diagnostics.Process.GetProcesses()){
      try{ if(p.MainWindowTitle.Contains(title) && p.MainWindowHandle!=IntPtr.Zero) return p.MainWindowHandle; }catch{}
    }
    return IntPtr.Zero;
  }
}
"@
[W]::SetProcessDPIAware() | Out-Null
$h=[W]::Find($Title)
if($h -eq [IntPtr]::Zero){ Write-Output "NOWINDOW"; exit 1 }
[W]::ShowWindow($h,9) | Out-Null; [W]::SetForegroundWindow($h) | Out-Null; Start-Sleep -Milliseconds 300
$r=New-Object W+RECT; [W]::GetWindowRect($h,[ref]$r) | Out-Null
$c=New-Object W+RECT; [W]::GetClientRect($h,[ref]$c) | Out-Null
$o=[W]::Origin($h); $w=$c.R; $ht=$c.B
switch($Action){
  "rect"  { Write-Output ("win {0},{1} {2}x{3} | client origin {4},{5} size {6}x{7}" -f $r.L,$r.T,($r.R-$r.L),($r.B-$r.T),$o.X,$o.Y,$w,$ht) }
  "click" { [W]::Click($o.X+$X,$o.Y+$Y); Write-Output "clicked client $X,$Y => screen $($o.X+$X),$($o.Y+$Y)" }
  "paste" { [W]::Paste($Text); Write-Output "pasted $($Text.Length)" }
  "key"   { [W]::Key([byte]$X); Write-Output "key $X" }
  "combo" { [W]::keybd_event(0x11,0,0,[UIntPtr]::Zero); Start-Sleep -Milliseconds 60; [W]::Key([byte]$X); [W]::keybd_event(0x11,0,2,[UIntPtr]::Zero); Write-Output "combo ctrl+$X" }
  "wheel" { for($i=0;$i -lt $Y;$i++){ [W]::Wheel($X,$o.X+[int]($w/2),$o.Y+[int]($ht/2)); Start-Sleep -Milliseconds 120 }; Write-Output "wheel $X x$Y" }
}
