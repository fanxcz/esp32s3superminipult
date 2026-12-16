"""Measure Pult HTTP initiation to focused desktop F8 event (no global hooks)."""
from dataclasses import dataclass
import queue
import statistics
import threading
import time
from pult_native import NativeClient, key


@dataclass
class Sample:
    start_ns: int
    event_ns: int | None = None
    ack_ns: int | None = None
    invalid: bool = False

    def event(self, stamp: int):
        if not self.invalid and self.event_ns is None and stamp >= self.start_ns:
            self.event_ns = stamp

    def ack(self, stamp: int):
        if not self.invalid and stamp >= self.start_ns:
            self.ack_ns = stamp

    def result(self):
        if self.invalid or self.event_ns is None or self.ack_ns is None:
            return None
        return (self.event_ns - self.start_ns) / 1e6


def summary(samples):
    if not samples:
        return None
    ordered = sorted(samples)
    # Nearest-rank p95, suitable even for small sample counts.
    rank = (95 * len(ordered) + 99) // 100
    return (len(ordered), statistics.median(ordered), ordered[rank - 1], ordered[-1])


def main():
    import tkinter as tk
    from tkinter import ttk
    root = tk.Tk()
    root.title("Pult 6 — OS latency probe")
    root.geometry("580x330")
    panel = ttk.Frame(root, padding=20)
    panel.pack(fill="both", expand=True)
    ttk.Label(panel, text="Host input latency — F8", font=("TkDefaultFont", 18, "bold")).pack(anchor="w")
    ttk.Label(panel, wraplength=520, text="Connect this computer to Pult's private Wi-Fi and USB HID. Enter the physical UART PIN, then click once. Keep this window focused; do not press F8 yourself. No global keyboard monitoring.").pack(anchor="w", pady=10)
    pin = ttk.Entry(panel, show="*", width=40)
    pin.pack(anchor="w")
    status = tk.StringVar(value="Ready")
    stats = tk.StringVar(value="No valid samples")
    results = queue.SimpleQueue()
    samples = []
    current = None
    running = False

    def send(client):
        try:
            client.send(key(0, 65))  # F8; explicitly triggered, never a macro.
            results.put((time.perf_counter_ns(), None))
        except (OSError, ValueError):
            results.put((None, "Network error; command not replayed"))
        finally:
            client.close()

    def start():
        nonlocal current, running
        if running:
            return
        try:
            client = NativeClient(pin.get())
        except ValueError:
            status.set("Enter the 32-character UART PIN")
            return
        root.focus_set()
        current = Sample(time.perf_counter_ns())
        running = True
        button.configure(state="disabled")
        status.set("Waiting for F8 in this window…")
        threading.Thread(target=send, args=(client,), daemon=True).start()

    def received(_event):
        if current is not None and running and root.focus_get() is not None:
            current.event(time.perf_counter_ns())
        return "break"

    def check_focus():
        if running and current is not None and root.focus_get() is None:
            current.invalid = True

    def poll():
        nonlocal running, current
        if running and current is not None:
            try:
                stamp, error = results.get_nowait()
                if error:
                    current.invalid = True
                    current.ack_ns = 0  # Worker finished even when transport failed.
                    status.set(error)
                else:
                    if current.invalid:
                        current.ack_ns = stamp
                    else:
                        current.ack(stamp)
            except queue.Empty:
                pass
            expired = time.perf_counter_ns() - current.start_ns > 2_500_000_000
            value = current.result()
            if current.ack_ns is not None and (value is not None or current.invalid or expired):
                if value is not None and not expired:
                    samples.append(value)
                    count, median, p95, maximum = summary(samples)
                    status.set(f"Last OS event: {value:.2f} ms")
                    stats.set(f"n={count}   median {median:.2f} ms   p95 {p95:.2f} ms   max {maximum:.2f} ms")
                elif not current.invalid:
                    status.set("No valid F8 event within 2.5 s")
                elif current.ack_ns:
                    status.set("Focus lost; sample discarded")
                running = False
                current = None
                button.configure(state="normal")
        root.after(10, poll)

    button = ttk.Button(panel, text="Send one F8 test", command=start)
    button.pack(anchor="w", pady=12)
    ttk.Label(panel, textvariable=status).pack(anchor="w")
    ttk.Label(panel, textvariable=stats).pack(anchor="w", pady=8)
    root.bind("<F8>", received)
    root.bind("<FocusOut>", lambda _: root.after_idle(check_focus))
    root.after(10, poll)
    root.mainloop()


if __name__ == "__main__":
    main()
