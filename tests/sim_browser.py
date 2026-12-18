from pathlib import Path
from playwright.sync_api import sync_playwright
import shutil
with sync_playwright() as pw:
    browser=pw.chromium.launch()
    for width in [390,1280]:
        p=browser.new_page(viewport=dict(width=width,height=850))
        errors=[]
        p.on('pageerror',lambda e: errors.append(str(e)))
        p.goto((Path(__file__).resolve().parents[1]/'site/simulator.html').as_uri())
        p.set_default_timeout(2500)
        p.locator('[data-key="80"]').first.click()
        p.wait_for_timeout(150)
        print(width,errors,p.locator('#history').inner_text()[:100],p.evaluate('document.documentElement.scrollWidth'))
        assert '06 03 00 50' in p.locator('#history').inner_text()
        p.evaluate("""async()=>{
          const post=(path,body,headers)=>fetch(path,{method:'POST',body,headers});
          const check=ok=>{if(!ok)throw Error('simulation failed')};
          const frame=a=>post('/input',new Uint8Array(a));
          check(!(await frame([6,3])).ok);
          check((await frame([6,2,1,2,3,4,255,255])).ok);
          check(monitor.textContent.includes('65535'));
          await new Promise(r=>setTimeout(r,760));
          check(monitor.textContent.includes('HID —'));
          usbSwitch.click();check(!(await frame([6,4,0,0,0,0,0,0])).ok);usbSwitch.click();
          for(const prefix of ['', '/ram'])check((await post(prefix+'/file?name=A.TXT','abc')).ok);
          resetBoard.click();
          check((await fetch('/ram/files').then(r=>r.json())).length===0);
          check(await fetch('/file?name=A.TXT').then(r=>r.text())==='abc');
          boardProfile.value='OTA';boardProfile.onchange();
          check(!(await post('/ota','abc',{})).ok);
          check((await post('/ota','abc',{'X-Pult-SHA256':'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad'})).ok);
          check((await post('/ota/activate')).ok);resetBoard.click();
          check((await fetch('/status').then(r=>r.json())).ota_pending_verify);
          check((await post('/ota/confirm')).ok);
        }""")
        assert not errors,errors
    browser.close()
