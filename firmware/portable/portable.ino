#include <WiFi.h>
#include <WebServer.h>
#include <esp_random.h>

#include "PortableActions.h"
#include "FirmwareMode.h"
#include "PortableHal.h"

// Explicit declarations prevent Arduino sketch preprocessing from assigning C linkage.
void setup();
void loop();
void npp_hal_serial_poll();
void npp_hal_http_poll();
void npp_hal_idle();

#if PULT_NPP_FIRMWARE
extern "C" void npp_fw_step(void);
extern "C" bool npp_fw_action_allowed(bool authenticated, bool same_origin, bool connected, uint64_t elapsed_ms);
#endif

static WebServer server(80);
static char wifiName[24], wifiPassword[17], remotePin[9];
static uint32_t lastDesktopPing;
static bool desktopSeen;
static char serialLine[12];
static unsigned serialLength;
static bool serialOverflow;

static void sendSetup() {
    Serial.printf("PULT_SETUP Wi-Fi=%s password=%s login=pult pin=%s address=http://192.168.4.1/\n",
                  wifiName, wifiPassword, remotePin);
}

static const char PAGE[] = R"HTML(<!doctype html>
<html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Pult Portable 5.0.0</title>
<style>
*{box-sizing:border-box}body{max-width:38em;margin:auto;padding:20px;font:18px system-ui}
#pad{background:#e5efea;border:1px solid #67978a;border-radius:6px;min-height:180px;padding:18px;touch-action:none}
nav{display:flex;flex-wrap:wrap;gap:8px;margin:12px 0}button{font:inherit;padding:12px}output{display:block;min-height:2em}
</style>
<h1>Pult Portable 5.0.0</h1>
<p>Keep the desktop companion open. Drag to move the pointer.</p>
<div id="pad" aria-label="Trackpad">Trackpad</div>
<nav>
<button data-command="left">Left click</button><button data-command="right">Right click</button>
<button data-command="scroll 3">Scroll up</button><button data-command="scroll -3">Scroll down</button>
<button data-command="previous">Previous slide</button><button data-command="next">Next slide</button>
<button data-command="escape">Exit slideshow</button>
</nav>
<output id="result" aria-live="polite"></output>
<script>
const pad=document.getElementById('pad'),out=document.getElementById('result');
let busy=false,id=null,x=0,y=0,dx=0,dy=0;
async function send(action){
  if(busy)return;
  busy=true;
  try{
    const reply=await fetch('/action',{method:'POST',headers:{'Content-Type':'text/plain'},body:action});
    out.textContent=reply.ok?'Sent to companion':await reply.text();
  }catch{out.textContent='Connection lost'}finally{busy=false}
}
for(const button of document.querySelectorAll('button[data-command]'))button.onclick=()=>send(button.dataset.command);
pad.onpointerdown=e=>{if(id!==null)return;id=e.pointerId;pad.setPointerCapture(id);x=e.clientX;y=e.clientY;dx=0;dy=0};
pad.onpointermove=e=>{if(e.pointerId===id){dx+=e.clientX-x;dy+=e.clientY-y;x=e.clientX;y=e.clientY}};
pad.onlostpointercapture=()=>{id=null;dx=0;dy=0};
setInterval(()=>{
  if(id===null||busy)return;
  const bound=v=>Math.max(-127,Math.min(127,Math.trunc(v)));
  const mx=bound(dx),my=bound(dy);
  if(mx||my){dx-=mx;dy-=my;send('move '+mx+' '+my)}
},35);
</script>
)HTML";

void setup() {
    Serial.begin(115200);
    WiFi.mode(WIFI_AP);
    snprintf(wifiName, sizeof(wifiName), "Pult-%06lX", static_cast<unsigned long>(ESP.getEfuseMac() & 0xFFFFFF));
    snprintf(wifiPassword, sizeof(wifiPassword), "%08lX%08lX",
             static_cast<unsigned long>(esp_random()), static_cast<unsigned long>(esp_random()));
    snprintf(remotePin, sizeof(remotePin), "%08lu", static_cast<unsigned long>(esp_random() % 100000000));
    if (!WiFi.softAP(wifiName, wifiPassword)) {
        Serial.println("PULT_ERROR Wi-Fi startup failed");
        return;
    }
    sendSetup();
    const char* headers[] = {"Origin"};
    server.collectHeaders(headers, 1);
    server.on("/", HTTP_GET, [] {
        if (!server.authenticate("pult", remotePin)) { server.requestAuthentication(); return; }
        server.sendHeader("Cache-Control", "no-store");
        server.send(200, "text/html; charset=utf-8", PAGE);
    });
    server.on("/action", HTTP_POST, [] {
        if (server.header("Origin") != "http://192.168.4.1" || !server.authenticate("pult", remotePin)) {
            server.send(403, "text/plain", "Open the controller on the board Wi-Fi and sign in.");
            return;
        }
        const uint32_t elapsed = millis() - lastDesktopPing;
#if PULT_NPP_FIRMWARE
        if (!npp_fw_action_allowed(true, true, desktopSeen, elapsed)) {
#else
        if (!desktopSeen || !npp_fw_companion_ready(elapsed)) {
#endif
            server.send(409, "text/plain", "Start the desktop companion.");
            return;
        }
        const String line = server.arg("plain");
        PortableAction action{};
        if (line.length() > 18 || line.length() != strlen(line.c_str()) || !portableAction(line.c_str(), action)) {
            server.send(400, "text/plain", "Invalid action");
            return;
        }
        Serial.printf("PULT_INPUT %s %d %d\n", action.name, action.x, action.y);
        server.send(200, "text/plain", "Sent");
    });
    server.begin();
}

void npp_hal_serial_poll() {
    while (Serial.available()) {
        const int c = Serial.read();
        if (c == '\n') {
            serialLine[serialLength] = '\0';
            if (!serialOverflow && !strcmp(serialLine, "HELLO")) sendSetup();
            else if (!serialOverflow && !strcmp(serialLine, "PING")) {
                lastDesktopPing = millis();
                desktopSeen = true;
            }
            serialLength = 0;
            serialOverflow = false;
        } else if (c != '\r') {
            if (serialLength < sizeof(serialLine) - 1 && !serialOverflow) {
                serialLine[serialLength++] = static_cast<char>(c);
            } else {
                serialOverflow = true;
            }
        }
    }
}

void npp_hal_http_poll() { server.handleClient(); }
void npp_hal_idle() { delay(1); }

void loop() {
#if PULT_NPP_FIRMWARE
    npp_fw_step();
#else
    npp_hal_serial_poll();
    npp_hal_http_poll();
    npp_hal_idle();
#endif
}
