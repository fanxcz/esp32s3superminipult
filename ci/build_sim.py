from pathlib import Path
from base64 import b64encode
root = Path(__file__).resolve().parents[1]
src = (root/'firmware/native/main/page.html').read_text(encoding='utf8')
panel = """
<div style="background:#102e36;color:#dbfff5;padding:16px;border-radius:16px;margin:12px auto;max-width:1024px">
<div style="float:right;position:relative;width:clamp(84px,19%,145px);margin:0 0 10px 12px">
<img alt="ESP32-S3 SuperMini" style="display:block;width:100%" src="MODEL_DATA">
<i id="usbLamp" style="position:absolute;top:70%;left:40%;width:7%;aspect-ratio:1;border-radius:4px"></i>
<i id="rxLamp" style="position:absolute;top:70%;left:53%;width:7%;aspect-ratio:1;border-radius:4px"></i>
</div>
<strong>VIRTUAL S3 &nbsp; / &nbsp; PULT 06</strong> · Без подключения к устройствам
<div style="display:flex;flex-wrap:wrap;gap:12px;align-items:center;margin:10px 0">
<select id="boardProfile" aria-label="Профиль"><option>Storage</option><option>OTA</option></select>
<label style="color:inherit"><input type="checkbox" checked id="usbSwitch"> USB</label>
<button id="resetBoard">RESET</button></div>
<code id="monitor" style="color:#67efcd;white-space:pre-wrap"></code>
<details open><summary>Журнал пакетов</summary><pre id="history" style="height:5em;overflow:auto;color:inherit"></pre></details>
<button id="saveTrace" disabled>Скачать JSON · последние 64 пакета</button>
<button id="clearTrace">Очистить журнал</button><br>
<div style="clear:both"><a style="color:#ffcb6b" href="https://fanxcz.github.io/npp/scope/" target="_blank" rel="noopener">Scope 02 · анализ JSON ↗</a></div>
<small>Память до обновления вкладки. RESET очищает RAM. OTA моделирует состояния без запуска BIN.</small></div>
"""
panel = panel.replace('MODEL_DATA','data:image/webp;base64,' + b64encode((root/'site/supermini.webp').read_bytes()).decode())
start = src.index("async function openControl()")
end = src.index("async function send(", start)
src = src[:start] + """const offlineDemo=false;
async function transmit(data){
 const response=await fetch('/input',{method:'POST',body:data});
 return {code:response.status,message:await response.text()};
}
""" + src[end:]
src=src.replace("  void openControl();", "")
changes = [
    ("ESP32-S3 · Wi-Fi / USB HID","ESP32-S3 · Модель протокола · Без сети"),
    ("Файлы сохраняются после отключения питания.","Файлы сохраняются до обновления страницы."),
    ("let ws=null,wsOpening=false,wsPending=null,wsRetryAfter=0,rtt=0;", ""),
    ("formatBytes(s.free_heap)", "s.free_heap===undefined?'—':formatBytes(s.free_heap)"),
    ("s.accepted?", "s.input_mean_us!==undefined?"),
    ('</header>', '</header>'+panel),
    ('<script>', '<script>'+ (root/'site/board.js').read_text(encoding='utf8')+'\n'),
    ('link.href=prefix+"/file?name="+item.name;', '''link.href="#";link.onclick=async ev=>{
      ev.preventDefault();const res=await fetch(prefix+"/file?name="+item.name);
      if(!res.ok)return;const a=document.createElement("a");
      a.href=URL.createObjectURL(await res.blob());a.download=item.name;a.click();
      setTimeout(()=>URL.revokeObjectURL(a.href),1000)};'''),
    ('<meta charset="utf-8">',"""<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="connect-src 'none'">"""),
]
for old,new in changes:
    if src.count(old)!=1:
        raise ValueError(old)
    src=src.replace(old,new)
(root/'site/simulator.html').write_text(src,encoding='utf8')
