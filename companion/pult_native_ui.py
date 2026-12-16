"""Cross-platform local controller for Pult 6."""
import queue
import threading
import time
import tkinter as tk
from tkinter import ttk
from pult_native import NativeClient, mouse, game, key, click, neutral


class Remote(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Pult 6.0 Native · development")
        self.geometry("680x720")
        self.client = None
        self.work = queue.Queue(maxsize=1)
        self.results = queue.Queue()
        self.pending = []
        self.ready = self.busy = False
        self.epoch = 0
        self.dx = self.dy = 0
        self.last = None
        self.last_game = self.last_status = 0.0
        self.game_dirty = False
        self.buttons = 0
        self.closing = False
        self.axes = [tk.IntVar(value=0) for _ in range(4)]
        self.gain = tk.DoubleVar(value=1.0)
        self.secret = tk.StringVar()
        self.status = tk.StringVar(value="Connect to Pult6 Wi-Fi")
        threading.Thread(target=self.worker, daemon=True).start()
        panel = ttk.Frame(self, padding=16)
        panel.pack(fill="both", expand=True)
        ttk.Label(panel, text="Pult 6.0 · direct USB HID", font=("TkDefaultFont", 18, "bold")).pack(anchor="w")
        ttk.Label(panel, text="Enter the private 32-character UART PIN.").pack(anchor="w", pady=5)
        top = ttk.Frame(panel); top.pack(fill="x")
        ttk.Entry(top, textvariable=self.secret, show="*").pack(side="left", fill="x", expand=True)
        ttk.Button(top, text="Connect", command=self.connect).pack(side="left", padx=6)
        ttk.Label(panel, textvariable=self.status, wraplength=620).pack(anchor="w", pady=8)
        pad = tk.Canvas(panel, bg="#23374a", height=150, highlightthickness=0)
        pad.pack(fill="x")
        pad.create_text(20, 20, anchor="nw", text="Trackpad · drag here", fill="white")
        pad.bind("<ButtonPress-1>", lambda e: setattr(self, "last", (e.x, e.y)))
        pad.bind("<B1-Motion>", self.move)
        pad.bind("<ButtonRelease-1>", lambda e: setattr(self, "last", None))
        ttk.Scale(panel, from_=.5, to=3, variable=self.gain).pack(fill="x")
        self.row(panel, [("Left", click(1)), ("Right", click(2)), ("Middle", click(4)), ("Scroll up", mouse(0,0,0,3)), ("Scroll down", mouse(0,0,0,-3))])
        self.row(panel, [("Previous", key(0,80)), ("Next", key(0,79)), ("F5", key(0,62)), ("Esc", key(0,41)), ("Space", key(0,44))])
        macro=ttk.Frame(panel);macro.pack(fill="x",pady=4)
        self.macro=tk.StringVar(value="62,79,41")
        ttk.Entry(macro,textvariable=self.macro).pack(side="left",fill="x",expand=True)
        ttk.Button(macro,text="Run HID macro",command=self.run_macro).pack(side="left")
        ttk.Label(panel, text="Gamepad · four axes / 16 buttons", font=("TkDefaultFont", 13, "bold")).pack(anchor="w", pady=7)
        for label, variable in zip(("X", "Y", "RX", "RY"), self.axes):
            r=ttk.Frame(panel);r.pack(fill="x")
            ttk.Label(r,text=label,width=5).pack(side="left")
            scale=tk.Scale(r,from_=-127,to=127,orient="horizontal",variable=variable,showvalue=True,command=lambda _:self.dirty())
            scale.pack(side="left",fill="x",expand=True)
            scale.bind("<ButtonRelease-1>",lambda e,v=variable:(v.set(0),self.dirty()))
        for i in range(4):
            r=ttk.Frame(panel);r.pack(fill="x")
            for j in range(4):
                bit=1<<(i*4+j)
                b=ttk.Button(r,text=f"B{i*4+j+1}")
                b.pack(side="left",fill="x",expand=True)
                b.bind("<ButtonPress-1>",lambda e,m=bit:self.game_button(m,True))
                b.bind("<ButtonRelease-1>",lambda e,m=bit:self.game_button(m,False))
                b.bind("<Leave>",lambda e,m=bit:self.game_button(m,False))
        ttk.Button(panel,text="Release all",command=self.release).pack(fill="x",pady=8)
        self.protocol("WM_DELETE_WINDOW", self.close)
        self.bind("<FocusOut>", self.focus_out)
        self.after(8,self.tick)

    def row(self,parent,items):
        r=ttk.Frame(parent);r.pack(fill="x",pady=3)
        for title,packet in items:
            ttk.Button(r,text=title,command=lambda p=packet:self.offer(p)).pack(side="left",fill="x",expand=True)

    def connect(self):
        if self.busy:return
        try: client=NativeClient(self.secret.get().strip(),persistent=True)
        except ValueError as e:self.status.set(str(e));return
        if self.client:self.client.close()
        self.secret.set("");self.epoch+=1;self.client=client;self.ready=False;self.clear();self.dispatch(None)

    def run_macro(self):
        if not self.ready or self.busy or self.pending:return
        try:
            parts=[p.strip() for p in self.macro.get().split(",")]
            if not 1<=len(parts)<=8 or any(not p.isascii() or not p.isdigit() or len(p)>3 for p in parts):raise ValueError("Invalid macro")
            packets=[key(0,int(p)) for p in parts]
        except ValueError as error:self.status.set(str(error));return
        self.pending.extend(packets)

    def clear(self):
        self.pending.clear();self.dx=self.dy=self.buttons=0
        for axis in self.axes:axis.set(0)
        self.game_dirty=False

    def release(self):
        self.clear()
        if self.client:self.pending.append(neutral())

    def focus_out(self,event):
        self.after_idle(lambda: self.release() if self.focus_get() is None and not self.closing else None)

    def dirty(self):self.game_dirty=True

    def game_button(self,bit,down):
        if not self.ready:return
        self.buttons=(self.buttons|bit) if down else (self.buttons&~bit)
        self.game_dirty=True

    def move(self,event):
        if self.last is not None and self.ready:
            self.dx=max(-4096,min(4096,self.dx+(event.x-self.last[0])*self.gain.get()))
            self.dy=max(-4096,min(4096,self.dy+(event.y-self.last[1])*self.gain.get()))
        self.last=(event.x,event.y)

    def offer(self,packet):
        if self.ready and len(self.pending)<32:self.pending.append(packet)

    def dispatch(self,packet):
        if self.busy or not self.client:return
        self.busy=True
        if packet is None:self.last_status=time.monotonic()
        self.work.put_nowait((self.epoch,self.client,packet))

    def worker(self):
        while True:
            epoch,client,packet=self.work.get()
            try:
                if packet is None:
                    info=client.status()
                    ready=bool(info.get("usb"))
                    msg=f"Pult {info.get('version')} · USB {'OK' if ready else 'not ready'} · RAM {int(info.get('free_heap',0))//1024} KiB · PSRAM {int(info.get('psram_total',0))//1024} KiB"
                    if info.get("temperature_milli_c") is not None:msg+=f" · {int(info['temperature_milli_c'])/1000:.1f} °C"
                else:
                    client.send(packet);ready=True;msg="USB HID · OK"
                self.results.put((epoch,ready,msg))
            except Exception as e:self.results.put((epoch,False,str(e)))

    def tick(self):
        while not self.results.empty():
            epoch,ready,msg=self.results.get_nowait()
            if epoch!=self.epoch:continue
            self.busy=False;self.ready=ready;self.status.set(msg)
            if not ready:self.clear()
        if self.closing:
            if not self.busy:
                if self.pending:self.dispatch(self.pending.pop(0))
                else:
                    if self.client:self.client.close()
                    self.destroy();return
        elif not self.busy and self.client:
            now=time.monotonic()
            if self.pending:self.dispatch(self.pending.pop(0))
            elif self.ready:
                values=[v.get() for v in self.axes]
                if self.game_dirty or ((any(values) or self.buttons) and now-self.last_game>.12):
                    self.game_dirty=False;self.last_game=now;self.dispatch(game(*values,self.buttons))
                elif abs(self.dx)>=1 or abs(self.dy)>=1:
                    x=max(-127,min(127,int(self.dx)));y=max(-127,min(127,int(self.dy)))
                    self.dx-=x;self.dy-=y;self.dispatch(mouse(0,x,y))
                elif now-self.last_status>2.5:self.dispatch(None)
            elif now-self.last_status>2.5:self.dispatch(None)
        self.after(8,self.tick)

    def close(self):
        if self.closing:return
        self.closing=True;self.release()
        self.after(3500,self.destroy)


def run():
    Remote().mainloop()
