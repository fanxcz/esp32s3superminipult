param([switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -ReferencedAssemblies System.Windows.Forms -TypeDefinition @'
using System;
using System.Windows.Forms;
using System.Runtime.InteropServices;
public sealed class PultLayout : NativeWindow, IDisposable {
    [DllImport("user32.dll")] static extern bool RegisterHotKey(IntPtr hwnd,int id,uint mods,uint vk);
    [DllImport("user32.dll")] static extern bool UnregisterHotKey(IntPtr hwnd,int id);
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hwnd,IntPtr pid);
    [DllImport("user32.dll")] static extern IntPtr GetKeyboardLayout(uint thread);
    [DllImport("user32.dll",CharSet=CharSet.Unicode)] static extern IntPtr LoadKeyboardLayout(string name,uint flags);
    [DllImport("user32.dll",CharSet=CharSet.Unicode)] static extern IntPtr SendMessageTimeout(IntPtr w,uint msg,IntPtr wp,IntPtr lp,uint flags,uint timeout,out IntPtr result);
    readonly IntPtr en=LoadKeyboardLayout("00000409",0), ru=LoadKeyboardLayout("00000419",0);
    public PultLayout(){
        if(en==IntPtr.Zero || ru==IntPtr.Zero) throw new Exception("Install English (US) and Russian keyboards first.");
        CreateHandle(new CreateParams());
        if(!RegisterHotKey(Handle,23,0,0x86)||!RegisterHotKey(Handle,24,0,0x87)){
            Dispose();throw new Exception("F23 or F24 already in use. Close the other helper.");
        }
    }
    protected override void WndProc(ref Message m){
        if(m.Msg!=0x0312){base.WndProc(ref m);return;}
        IntPtr hwnd=GetForegroundWindow(), result;
        if(hwnd==IntPtr.Zero)return;
        IntPtr wanted=m.WParam.ToInt32()==23?ru:en;
        uint thread=GetWindowThreadProcessId(hwnd,IntPtr.Zero);
        if(GetKeyboardLayout(thread)!=wanted)
            SendMessageTimeout(hwnd,0x0050,IntPtr.Zero,wanted,2,180,out result);
        Console.WriteLine(GetKeyboardLayout(thread)==wanted?(wanted==ru?"RU":"EN"):"Layout switch failed. Check window and installed keyboards.");
    }
    public void Dispose(){
        if(Handle==IntPtr.Zero)return;
        UnregisterHotKey(Handle,23);UnregisterHotKey(Handle,24);DestroyHandle();
    }
}
'@
if ($CheckOnly) { Write-Host "Pult layout helper compiled"; return }
$window = New-Object PultLayout
try {
    Write-Host 'Pult 4.0 | Ready. F23 = Russian, F24 = English (US).'
    Write-Host 'Leave this window open. Focus your text editor. Turn off Caps Lock.'
    Write-Host 'Close this window to release both shortcuts.'
    [Windows.Forms.Application]::Run()
} finally { $window.Dispose() }
