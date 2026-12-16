"""Cross-platform local controller for Pult 6."""
import queue
import threading
import time
import tkinter as tk
from tkinter import ttk
from pult_native import NativeClient, mouse, game, key, click, neutral
from pult_native_usb import UsbClient


class Remote(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Pult 6 · fanxcz")
        self.geometry("740x640")
        self.minsize(680,590)
        style = ttk.Style(self)
        style.theme_use("clam")
        self.configure(bg="#101923")
        style.configure(".", background="#101923", foreground="#ecf4fa", font=("Segoe UI", 10),
                        borderwidth=0, troughcolor="#283c4c", fieldbackground="#203244")
        style.configure("TButton", background="#23384a", padding=(9,8))
        style.map("TButton", background=[("pressed","#136954"),("active","#345467")])
        style.configure("TNotebook.Tab", padding=(18,9), background="#192838")
        style.map("TNotebook.Tab", background=[("selected","#176250")])
        style.configure("TEntry", padding=7, insertcolor="white")
        style.configure("TProgressbar", background="#61d6b3")
        style.configure("TScale", background="#61d6b3")
        style.configure("Stop.TButton", background="#773b4a")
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
        self.status = tk.StringVar(value="Поиск платы…")
        self.disk = tk.StringVar(value="Хранилище · нет данных")
        self.usage = tk.DoubleVar()
        threading.Thread(target=self.worker, daemon=True).start()
        panel = ttk.Frame(self, padding=16)
        panel.pack(fill="both", expand=True)
        title=ttk.Frame(panel);title.pack(fill="x",pady=(0,8))
        ttk.Label(title, text="Pult 6", font=("Segoe UI", 22, "bold")).pack(side="left")
        ttk.Label(title,text="ESP32-S3   /   STORAGE",foreground="#75dfbf").pack(side="right")
        top = ttk.Frame(panel); top.pack(fill="x")
        ttk.Button(top, text="По USB", command=self.connect).pack(side="left")
        ttk.Label(top,text="PIN для Wi-Fi (если нужен)").pack(side="left",padx=9)
        ttk.Entry(top, textvariable=self.secret, show="•",width=12).pack(side="left", fill="x", expand=True)
        ttk.Button(top, text="По Wi-Fi", command=lambda:self.connect(False)).pack(side="left",padx=(8,0))
        ttk.Label(panel, textvariable=self.status, foreground="#75dfbf",wraplength=620).pack(anchor="w", pady=8)
        ttk.Button(panel,text="Отпустить всё     Esc",style="Stop.TButton",command=self.release).pack(side="bottom",fill="x",pady=(10,0))
        book=ttk.Notebook(panel);book.pack(fill="both",expand=True)
        control,gamepad,storage=[ttk.Frame(book,padding=12) for _ in range(3)]
        for tab,name in [(control,"Управление"),(gamepad,"Геймпад"),(storage,"Хранилище")]:
            book.add(tab,text=name)
        ttk.Label(storage,textvariable=self.disk,font=("Segoe UI",13,"bold")).pack(anchor="w",pady=12)
        ttk.Progressbar(storage,variable=self.usage,maximum=100).pack(fill="x")
        ttk.Label(storage,text="Для работы с файлами подключитесь к сети Pult6 на телефоне\nи откройте http://192.168.4.1 → Flash.\n\nUSB передаёт команды и показывает заполнение памяти.\nДиск в Проводнике не появляется.",justify="left").pack(anchor="w",pady=24)
        panel=control
        pad = tk.Canvas(panel, bg="#192c3d", height=104, highlightthickness=0)
        pad.pack(fill="both",expand=True)
        self.pad=pad
        self.pad_text=pad.create_text(20, 20, anchor="nw", text="", fill="#bed5e6",font=("Segoe UI",11))
        pad.bind("<ButtonPress-1>", lambda e: setattr(self, "last", (e.x, e.y)) if isinstance(self.client,NativeClient) else None)
        pad.bind("<B1-Motion>", self.move)
        pad.bind("<ButtonRelease-1>", lambda e: setattr(self, "last", None))
        ttk.Scale(panel, from_=.5, to=3, variable=self.gain).pack(fill="x")
        self.row(panel, [("←",mouse(0,-24,0)),("↑",mouse(0,0,-24)),("↓",mouse(0,0,24)),("→",mouse(0,24,0))])
        self.row(panel, [("Левая", click(1)), ("Правая", click(2)), ("Средняя", click(4)), ("Прокрутка ↑", mouse(0,0,0,3)), ("Прокрутка ↓", mouse(0,0,0,-3))])
        self.row(panel, [("Назад", key(0,80)), ("Далее", key(0,79)), ("F5", key(0,62)), ("Esc", key(0,41)), ("Пробел", key(0,44))])
        macro=ttk.Frame(panel);macro.pack(fill="x",pady=4)
        self.macro=tk.StringVar(value="62,79,41")
        ttk.Entry(macro,textvariable=self.macro).pack(side="left",fill="x",expand=True)
        ttk.Button(macro,text="Отправить HID-коды",command=self.run_macro).pack(side="left")
        panel=gamepad
        ttk.Label(panel, text="4 оси   /   16 кнопок", font=("Segoe UI", 13, "bold")).pack(anchor="w", pady=7)
        for label, variable in zip(("X", "Y", "RX", "RY"), self.axes):
            r=ttk.Frame(panel);r.pack(fill="x")
            ttk.Label(r,text=label,width=5).pack(side="left")
            scale=tk.Scale(r,from_=-127,to=127,orient="horizontal",variable=variable,showvalue=True,command=lambda _:self.dirty(),bg="#101923",fg="white",troughcolor="#23384a",activebackground="#61d6b3",highlightthickness=0)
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
        self.bind("<Escape>",lambda e:self.release())
        book.bind("<<NotebookTabChanged>>",lambda e:self.release() if self.ready else None)
        self.protocol("WM_DELETE_WINDOW", self.close)
        self.bind("<FocusOut>", self.focus_out)
        self.after(8,self.tick)
        self.after(100,self.connect)

    def row(self,parent,items):
        r=ttk.Frame(parent);r.pack(fill="x",pady=3)
        for title,packet in items:
            ttk.Button(r,text=title,command=lambda p=packet:self.offer(p)).pack(side="left",fill="x",expand=True)

    def connect(self, usb=True):
        if self.busy:return
        try: client=UsbClient() if usb else NativeClient(self.secret.get().strip(),persistent=True)
        except ValueError as e:self.status.set(str(e));return
        if self.client:self.client.close()
        self.pad.itemconfigure(self.pad_text,text="USB  ·  Управляйте курсором стрелками ниже.\nПеред кликом или нажатием клавиши пульт свернётся." if usb else "Wi-Fi  ·  Проведите мышью с зажатой левой кнопкой")
        self.status.set("Подключение…")
        self.last=None
        self.secret.set("");self.epoch+=1;self.client=client;self.ready=False;self.clear();self.dispatch(None)

    def run_macro(self):
        if not self.ready or self.busy or self.pending:return
        try:
            parts=[p.strip() for p in self.macro.get().split(",")]
            if not 1<=len(parts)<=8 or any(not p.isascii() or not p.isdigit() or len(p)>3 for p in parts):raise ValueError("Invalid macro")
            packets=[key(0,int(p)) for p in parts]
        except ValueError as error:self.status.set(str(error));return
        self.offer_many(packets)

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
        self.offer_many([packet])

    def offer_many(self, packets):
        if not self.ready or self.closing or len(self.pending)+len(packets)>32:
            return
        # A USB click must not hit its own button and repeatedly trigger itself.
        if isinstance(self.client,UsbClient) and packets[0][1] in (3,5):
            epoch=self.epoch
            self.iconify()
            def deliver():
                if self.state()=="iconic" and self.ready and not self.closing and epoch==self.epoch:
                    self.pending.extend(packets)
            self.after(250,deliver)
        else:
            self.pending.extend(packets)

    def dispatch(self,packet):
        if self.busy or not self.client:return
        self.busy=True
        if packet is None:self.last_status=time.monotonic()
        self.work.put_nowait((self.epoch,self.client,packet))

    def worker(self):
        while True:
            epoch,client,packet=self.work.get()
            try:
                info=None
                if packet is None:
                    info=client.status()
                    ready=bool(info.get("usb"))
                    msg=("USB" if isinstance(client,UsbClient) else "Wi-Fi")+"  ·  "+("Плата подключена" if ready else "Ожидание USB HID")
                    if info.get("temperature_milli_c") is not None:msg+=f" · {int(info['temperature_milli_c'])/1000:.1f} °C"
                else:
                    client.send(packet);ready=True;msg="Команда принята"
                self.results.put((epoch,ready,msg,info))
            except Exception as e:self.results.put((epoch,False,str(e),None))

    def tick(self):
        while not self.results.empty():
            epoch,ready,msg,info=self.results.get_nowait()
            if epoch!=self.epoch:continue
            self.busy=False;self.ready=ready;self.status.set(msg)
            if info is not None or not ready:
                total=(info or {}).get("fat_capacity",0)
                free=(info or {}).get("fat_free",0)
                self.disk.set(f"Flash  ·  свободно {free/1048576:.2f} из {total/1048576:.2f} МиБ" if total else "Хранилище недоступно")
                self.usage.set(100*(total-free)/total if total else 0)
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
