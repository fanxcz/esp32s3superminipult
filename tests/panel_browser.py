"""Exercise the actual control page offline. Requires Playwright and Chromium."""
import os
from pathlib import Path

from playwright.sync_api import sync_playwright


PAGE = Path(__file__).resolve().parents[1] / "firmware/native/main/page.html"


def main():
    with sync_playwright() as pw:
        browser = pw.chromium.launch(channel=os.getenv("PULT_BROWSER"), executable_path=os.getenv("PULT_CHROMIUM"))
        page = browser.new_page(viewport={"width": 390, "height": 844})
        errors = []
        page.on("pageerror", lambda error: errors.append(str(error)))
        page.route("**/*", lambda route: route.fulfill(path=PAGE, content_type="text/html")
                   if route.request.url == "http://pult.test/" else route.abort())
        # Drive pump ticks explicitly so assertions don't depend on timer scheduling.
        page.add_init_script("""
          window.setInterval = () => 0;
          window.framesSent = [];
          window.fetch = async (url, opts) => {
            if (url === '/status') return Response.json({protocol:6,usb:true,version:'test',free_heap:4096,temperature_milli_c:null});
            if (url !== '/input') return new Response('', {status:403});
            framesSent.push(Array.from(opts.body));
            if (window.hold) return new Promise(resolve => window.finish = resolve);
            return new Response('', {status:window.reply || 200});
          };
        """)
        page.goto("http://pult.test/")
        page.locator("#appProfile").select_option("custom")
        page.locator("#appPanel summary").click()
        page.locator("#addKey").click()
        rows = page.locator("#editRows fieldset")
        rows.last.locator("input").first.fill("Test")
        rows.last.get_by_text("Ctrl").click()
        rows.last.get_by_text("↑").click()
        assert page.evaluate("JSON.parse(profileJson.value).buttons[0]") == {"label":"Test", "code":4, "mod":1}
        rows.first.get_by_text("Удалить").click()
        assert rows.count() == 1 and page.evaluate("framesSent.length") == 0
        page.locator("#profileJson").fill('{"name":"Demo","buttons":[{"label":"A","code":4,"mod":1}]}')
        page.locator("#saveProfile").click()
        page.reload()
        page.locator("#appProfile").select_option("custom")
        assert page.evaluate("framesSent") == []
        page.evaluate("window.reply = 403")
        page.locator("#profileButtons button", has_text="A").click()
        page.wait_for_function("!busy")
        page.evaluate("async () => {for(let i=0;i<5;i++) await pump()}")
        assert page.evaluate("framesSent") == [[6, 3, 1, 4, 0, 0, 0, 0]]

        # A late error for an earlier command must not discard a pending release.
        page.evaluate("window.hold = true")
        page.locator("#profileButtons button").click()
        page.locator("#neutral").click()
        page.evaluate("window.hold=false; window.reply=200; finish(new Response('',{status:403}))")
        page.wait_for_function("!busy")
        page.evaluate("pump()")
        assert page.evaluate("framesSent.at(-1)") == [6, 4, 0, 0, 0, 0, 0, 0]
        page.locator('#appPanel summary').click()
        page.locator('#importPanel').set_input_files(PAGE.parents[3]/'panels/studio.json')
        tiles = page.locator('#draftGrid button')
        tiles.nth(4).wait_for(timeout=3000)
        assert page.locator('#profileButtons button').count() == 1
        original = page.viewport_size
        for width in (320, 390, 430):
            page.set_viewport_size({'width':width, 'height':800})
            assert page.evaluate('document.documentElement.scrollWidth <= innerWidth')
        page.set_viewport_size(original)
        tiles.first.drag_to(tiles.nth(1))
        assert tiles.first.text_content() == 'Найти'
        page.locator('#undoPanel').click()
        assert tiles.first.text_content() == 'Сохранить'
        page.locator('#redoPanel').click()
        assert tiles.first.text_content() == 'Найти'
        page.locator('#saveProfile').click()
        assert page.evaluate('framesSent.slice(2).every(p => p[1] === 4)')
        page.locator('#profileButtons .wideKey').click()
        page.wait_for_function('!busy')
        assert page.evaluate('framesSent.at(-1)') == [6, 6, 205, 0, 0, 0, 0, 0]
        page.evaluate("pointer=7; dx=22; dy=-10; neutral()")
        page.wait_for_function("!busy")
        assert page.evaluate("pointer===null && dx===0 && dy===0 && !gameDirty")
        page.evaluate("window.reply=403")
        page.evaluate("otaAction('/ota/activate','',{})")
        assert "отменено" in page.locator('#otaStatus').text_content()
        assert not errors, errors
        demo = browser.new_page()
        requests = []
        demo.on('request', lambda r: requests.append(r.url) if not r.url.startswith('file:') else None)
        demo.goto(PAGE.as_uri())
        demo.locator('#appProfile').select_option('youtube')
        demo.locator('#profileButtons button').first.click()
        demo.wait_for_function("document.querySelector('#packet').textContent === '06 03 00 0e 00 00 00 00'", timeout=3000)
        assert not requests, requests
        browser.close()
        print("PASS: profile persistence, input failure recovery and release ordering")


if __name__ == "__main__":
    main()
