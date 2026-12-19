"""Cross-platform local controller for Pult 6."""
import queue
import sys
import threading
import time
import tkinter as tk
from tkinter import ttk, filedialog, messagebox, simpledialog
from pathlib import Path
import pult_files
import pult_native_panel as panels
from pult_native import NativeClient, mouse, game, key, click, neutral, media
from pult_native_usb import UsbClient


class Remote(tk.Tk):
    def __init__(self):
        super().__init__()
        self.title("Pult 6 Native · fanxcz")
        self.geometry("820x720")
        self.minsize(690,630)
        art=Path(__file__).with_name("art")
        self.images={p.stem:tk.PhotoImage(file=str(p)) for p in art.glob("*.png")}
        self.iconphoto(True,self.images["pult"])
        self.file_events=queue.Queue()
        self.file_busy=False
        self.listed=None
        style = ttk.Style(self)
        style.theme_use("clam")
        self.configure(bg="#161b1c")
        style.configure(".", background="#161b1c", foreground="#ecf4fa", font=("Segoe UI", 10),
                        borderwidth=0, troughcolor="#283c4c", fieldbackground="#222b2b")
        style.configure("TButton", background="#293132", padding=(9,8))
        style.map("TButton", background=[("pressed","#136954"),("active","#374443")])
        style.configure("TNotebook",borderwidth=0)
        style.configure("TNotebook.Tab", padding=(9,7), background="#202728")
        style.map("TNotebook.Tab", background=[("selected","#275846")])
        style.configure("TEntry", padding=7, insertcolor="white")
        style.configure("TProgressbar", background="#97d7bc")
        style.configure("TScale", background="#97d7bc")
        style.configure("Stop.TButton", background="#773b4a")
        style.configure("Treeview",rowheight=32,background="#1a2122",fieldbackground="#1a2122")
        style.configure("Treeview.Heading",background="#293132",padding=6)
        style.map("Treeview",background=[("selected","#24665f")])
        style.configure("Mint.TButton",background="#97d7bc",foreground="#102134")
        style.map("Mint.TButton",background=[("active","#b3f6e8")])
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
        panel = ttk.Frame(self, padding=12)
        panel.pack(fill="both", expand=True)
        title=ttk.Frame(panel);title.pack(fill="x",pady=(0,8))
        ttk.Label(title, text="  Pult 6 Native", image=self.images["pult"],compound="left",font=("Segoe UI", 15, "bold")).pack(side="left")
        ttk.Label(title,text="ESP32-S3   /   HID V6",foreground="#97d7bc").pack(side="right")
        top = ttk.Frame(panel); top.pack(fill="x")
        ttk.Button(top, text="По USB", style="Mint.TButton",command=self.connect).pack(side="left")
        ttk.Label(top,text="PIN для Wi-Fi (если нужен)").pack(side="left",padx=9)
        ttk.Entry(top, textvariable=self.secret, show="•",width=12).pack(side="left", fill="x", expand=True)
        ttk.Button(top, text="По Wi-Fi", command=lambda:self.connect(False)).pack(side="left",padx=(8,0))
        ttk.Label(panel, textvariable=self.status, foreground="#97d7bc",wraplength=620).pack(anchor="w", pady=8)
        ttk.Button(panel,text="Отпустить всё     Esc",style="Stop.TButton",command=self.release).pack(side="bottom",fill="x",pady=(10,0))
        book=ttk.Notebook(panel);book.pack(fill="both",expand=True)
        control,gamepad,storage=[ttk.Frame(book,padding=12) for _ in range(3)]
        for tab,name in [(control,"Управление"),(gamepad,"Геймпад"),(storage,"Хранилище")]:
            book.add(tab,text=name)
        shortcuts=ttk.Frame(book,padding=14)
        book.add(shortcuts,text="Медиа и ПК")
        for title,rows in [
            ("Звук и видео",[
                [("Тише",media(234)),("Без звука",media(226)),("Громче",media(233))],
                [("Назад",media(182)),("Пуск / пауза",media(205)),("Вперёд",media(181)),("Стоп",media(183))],
                [("Яркость −",media(112)),("Яркость +",media(111))]]),
            ("Окна · Windows",[
                [("Смена окна",key(4,43)),("Рабочий стол",key(8,7)),("Обзор",key(8,43))],
                [("Диспетчер задач",key(3,41)),("Снимок",key(0,70)),("Проводник",key(8,8))]]),
            ("Редактирование",[
                [("Копировать",key(1,6)),("Вставить",key(1,25)),("Отменить",key(1,29)),("Сохранить",key(1,22))]])
        ]:
            ttk.Label(shortcuts,text=title,foreground="#97d7bc",font=("Segoe UI",12,"bold")).pack(anchor="w",pady=4)
            for items in rows:self.row(shortcuts,items)
        ttk.Label(shortcuts,text="Для мультимедиа нужна прошивка Native с Consumer Control.").pack(anchor="w",pady=6)
        custom=ttk.Frame(book,padding=10)
        book.add(custom,text="Панели")
        bar=ttk.Frame(custom);bar.pack(fill="x")
        ttk.Button(bar,text="Открыть JSON",command=self.open_panel).pack(side="left")
        demo_root=Path(getattr(sys, '_MEIPASS', Path(__file__).resolve().parents[1]))
        demo=demo_root / 'panels' / 'studio.json'
        if demo.is_file():
            ttk.Button(bar,text="Studio + Media",command=lambda:self.load_panel(demo)).pack(side="left",padx=5)
        self.preview=tk.BooleanVar(value=True)
        ttk.Checkbutton(bar,text="Только просмотр",variable=self.preview).pack(side="right")
        self.panel_name=tk.StringVar(value="Откройте панель, экспортированную из Web")
        self.panel_note=tk.StringVar()
        ttk.Label(custom,textvariable=self.panel_name,foreground="#97d7bc").pack(anchor="w",pady=6)
        ttk.Label(custom,textvariable=self.panel_note).pack(side="bottom",fill="x")
        self.panel_keys=ttk.Frame(custom);self.panel_keys.pack(fill="both",expand=True)
        self.book,self.storage=book,storage
        ttk.Label(storage,textvariable=self.disk,font=("Segoe UI",13,"bold")).pack(anchor="w",pady=12)
        ttk.Progressbar(storage,variable=self.usage,maximum=100).pack(fill="x")
        actions=ttk.Frame(storage);actions.pack(fill="x",pady=10)
        for op,text,icon in [("P","На плату","upload"),("G","На ПК","download"),("L","Обновить","folder"),("D","Удалить",None)]:
            ttk.Button(actions,text=text,image=self.images[icon] if icon else "",compound="left",
                       command=lambda o=op:self.files(o)).pack(side="left",expand=True,fill="x",padx=2)
        self.file_note=tk.StringVar(value="USB  /  Имена 8.3  ·  до 2 МиБ")
        ttk.Label(storage,textvariable=self.file_note,foreground="#97d7bc",wraplength=620).pack(side="bottom",anchor="w",pady=5)
        self.table=ttk.Treeview(storage,columns=("name","size"),show="headings",selectmode="browse",height=4)
        self.table.heading("name",text="Имя файла");self.table.heading("size",text="Размер")
        self.table.column("size",anchor="center")
        bar=ttk.Scrollbar(storage,command=self.table.yview)
        bar.pack(side="right",fill="y");self.table.configure(yscrollcommand=bar.set)
        self.table.pack(fill="both",expand=True)
        self.table.bind("<Double-1>",lambda e:self.files("G"))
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
            scale=tk.Scale(r,from_=-127,to=127,orient="horizontal",variable=variable,showvalue=True,command=lambda _:self.dirty(),bg="#161b1c",fg="white",troughcolor="#293132",activebackground="#97d7bc",highlightthickness=0)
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
        book.bind("<<NotebookTabChanged>>",self.tab_changed)
        self.protocol("WM_DELETE_WINDOW", self.close)
        self.bind("<FocusOut>", self.focus_out)
        self.after(8,self.tick)
        self.after(100,self.connect)

    def open_panel(self):
        path=filedialog.askopenfilename(parent=self,filetypes=[("Pult JSON","*.json")])
        if path:self.load_panel(path)

    def load_panel(self,path):
        try:
            with open(path,"rb") as handle:
                panel=panels.decode(handle.read(panels.LIMIT+1))
        except (ValueError,OSError) as exc:
            messagebox.showerror("Панели",str(exc),parent=self)
            return
        self.preview.set(True)
        self.panel_note.set("Нажмите кнопку для просмотра пакета")
        self.panel_name.set(panel["name"])
        for widget in self.panel_keys.winfo_children():widget.destroy()
        for group in panels.rows(panel["buttons"]):
            row=ttk.Frame(self.panel_keys);row.pack(fill="both",expand=True,pady=2)
            row.rowconfigure(0,weight=1)
            for i,key in enumerate(group):
                row.columnconfigure(i,weight=1,uniform="keys")
                ttk.Button(row,text=key["label"],padding=4,
                           command=lambda b=key:self.panel_press(b)).grid(row=0,column=i,sticky="nsew",padx=2)

    def panel_press(self,key):
        report=panels.packet(key)
        if self.preview.get():
            self.panel_note.set("V6 · "+report.hex(" "))
        elif self.ready:
            self.panel_note.set("")
            self.offer(report)
        else:
            self.panel_note.set("Сначала подключите устройство")

    def tab_changed(self,event):
        if self.ready:self.release()
        self.listed=None

    def files(self,op):
        if self.file_busy:return
        if not self.ready or not isinstance(self.client,UsbClient):
            self.file_note.set("Подключите плату по USB. Для Wi-Fi откройте http://192.168.4.1")
            return
        serial=self.client.serial
        name,path="",None
        if op=="P":
            path=filedialog.askopenfilename()
            if not path:return
            name=simpledialog.askstring("На плату","Имя 8.3: латиница, цифры, _ и -",initialvalue=Path(path).name)
            if not name:return
        elif op in ("G","D"):
            chosen=self.table.selection()
            if not chosen:
                self.file_note.set("Выберите файл в списке");return
            name=chosen[0]
            if op=="D" and not messagebox.askyesno("Удалить файл",f"Удалить {name} с платы?"):return
            if op=="G":
                path=filedialog.asksaveasfilename(initialfile=name)
                if not path:return
                if Path(path).exists():
                    self.file_note.set("Выберите новое имя, чтобы сохранить оба файла");return
        def transfer():
            try:
                rows=pult_files.run(serial,op,name,path,lambda p:self.file_events.put(("progress",f"{name}  ·  {p:.0f}%")))
                self.file_events.put(("done",rows))
            except Exception as exc:self.file_events.put(("error",str(exc)))
        self.file_note.set("Обмен по USB…");self.file_busy=True
        threading.Thread(target=transfer,daemon=True).start()

    def row(self,parent,items):
        r=ttk.Frame(parent);r.pack(fill="x",pady=3)
        for title,packet in items:
            ttk.Button(r,text=title,command=lambda p=packet:self.offer(p)).pack(side="left",fill="x",expand=True)

    def connect(self, usb=True):
        if self.busy or self.file_busy:return
        self.listed=None
        self.table.delete(*self.table.get_children())
        self.file_note.set("USB  /  Имена 8.3  ·  до 2 МиБ" if usb else "Файлы по Wi-Fi: http://192.168.4.1")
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
        self.last=None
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
        while not self.file_events.empty():
            kind,value=self.file_events.get_nowait()
            if kind!="progress":self.file_busy=False
            if kind=="done":
                self.table.delete(*self.table.get_children())
                for name,size in sorted(value):
                    self.table.insert("","end",iid=name,values=(name,f"{size:,} Б".replace(","," ")))
                self.file_note.set(f"Файлов: {len(value)}   /   Имена 8.3  ·  до 2 МиБ")
                self.last_status=0
            else:self.file_note.set(value)
        if self.ready and isinstance(self.client,UsbClient) and not self.file_busy and not self.closing and self.book.select()==str(self.storage) and not self.listed:
            self.listed=True
            self.files("L")
        while not self.results.empty():
            epoch,ready,msg,info=self.results.get_nowait()
            if epoch!=self.epoch:continue
            self.busy=False;self.ready=ready;self.status.set(msg)
            if info is not None or not ready:
                total=(info or {}).get("fat_capacity",0)
                free=(info or {}).get("fat_free",0)
                self.disk.set(f"Flash  ·  свободно {free/1048576:.2f} из {total/1048576:.2f} МиБ" if total else "Хранилище недоступно")
                self.usage.set(100*(total-free)/total if total else 0)
            if not ready:self.clear();self.listed=None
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
        if self.file_busy:
            self.file_note.set("Дождитесь завершения передачи");return
        if self.closing:return
        self.closing=True;self.release()
        self.after(3500,self.destroy)


def run():
    Remote().mainloop()
