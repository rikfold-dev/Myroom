import json
import os
import secrets
import threading
import time
import tkinter as tk
from tkinter import messagebox
from pathlib import Path
import websocket

APP_DIR = Path(os.getenv("APPDATA", str(Path.home()))) / "Myroom"
APP_DIR.mkdir(parents=True, exist_ok=True)
CONFIG = APP_DIR / "config.json"
DEFAULT_SERVER = "wss://YOUR-WORKER.workers.dev/ws/"

def load_config():
    try:
        return json.loads(CONFIG.read_text(encoding="utf-8"))
    except Exception:
        return {}

def save_config(data):
    CONFIG.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")

class Myroom:
    def __init__(self, root):
        self.root = root
        self.root.title("Myroom")
        self.root.geometry("390x300")
        self.root.resizable(False, False)
        self.root.configure(bg="#111315")
        self.cfg = load_config()
        self.key = self.cfg.get("key") or secrets.token_hex(16)
        self.server = self.cfg.get("server", DEFAULT_SERVER)
        self.ws = None
        self.stop_event = threading.Event()
        self.connected = False

        tk.Label(root, text="MYROOM", bg="#111315", fg="#f2f2f2",
                 font=("Segoe UI", 19, "bold")).pack(pady=(18, 8))
        self.status = tk.Label(root, text="Подключение к серверу…", bg="#111315",
                               fg="#e0b15b", font=("Segoe UI", 10))
        self.status.pack(pady=4)
        tk.Label(root, text="Секретный ключ для телефона", bg="#111315",
                 fg="#9da3aa", font=("Segoe UI", 9)).pack(pady=(12, 3))
        self.key_label = tk.Label(root, text=self.key, bg="#202428", fg="#f2f2f2",
                                  font=("Consolas", 10), padx=10, pady=8)
        self.key_label.pack(fill="x", padx=22)
        tk.Button(root, text="Скопировать ключ", command=self.copy_key,
                  bg="#30363d", fg="white", relief="flat").pack(pady=8)
        self.unpair_btn = tk.Button(root, text="Отвязать телефон", command=self.unpair,
                                    bg="#30363d", fg="white", relief="flat")
        self.unpair_btn.pack(pady=3)
        tk.Button(root, text="Создать новую привязку", command=self.new_pair,
                  bg="#30363d", fg="white", relief="flat").pack(pady=3)
        tk.Label(root, text="Не закрывайте программу для управления ПК.",
                 bg="#111315", fg="#737b84", font=("Segoe UI", 8)).pack(side="bottom", pady=12)

        self.persist()
        self.connect_loop = threading.Thread(target=self.connection_loop, daemon=True)
        self.connect_loop.start()
        self.root.protocol("WM_DELETE_WINDOW", self.close)

    def persist(self):
        save_config({"key": self.key, "server": self.server})

    def copy_key(self):
        self.root.clipboard_clear()
        self.root.clipboard_append(self.key)
        self.status.config(text="Ключ скопирован", fg="#78c68b")

    def set_status(self, text, color):
        self.root.after(0, lambda: self.status.config(text=text, fg=color))

    def connection_loop(self):
        while not self.stop_event.is_set():
            try:
                url = self.server.rstrip("/") + "/" + self.key + "?role=pc"
                self.ws = websocket.create_connection(url, timeout=8, ping_interval=20)
                self.connected = True
                self.set_status("Сервер подключён · ожидаем телефон", "#78c68b")
                while not self.stop_event.is_set():
                    raw = self.ws.recv()
                    if not raw:
                        break
                    try:
                        msg = json.loads(raw)
                    except Exception:
                        continue
                    kind = msg.get("type")
                    if kind == "peer_online":
                        self.set_status("Телефон подключён", "#78c68b")
                    elif kind == "peer_offline":
                        self.set_status("Телефон не в сети", "#e0b15b")
                    elif kind == "waiting":
                        self.set_status("Сервер подключён · ожидаем телефон", "#e0b15b")
                    elif kind == "shutdown":
                        self.set_status("Получена команда выключения ПК", "#e07b70")
                        os.system("shutdown /s /t 0")
                    elif kind == "unpair":
                        self.key = ""
                        self.persist()
                        self.set_status("Привязка удалена · создайте новую", "#e0b15b")
                        try: self.ws.close()
                        except Exception: pass
                        break
            except Exception:
                self.connected = False
                self.set_status("Нет связи с сервером · повторное подключение…", "#e0b15b")
            finally:
                self.connected = False
                try:
                    if self.ws: self.ws.close()
                except Exception:
                    pass
                self.ws = None
            for _ in range(3):
                if self.stop_event.is_set(): break
                time.sleep(1)

    def unpair(self):
        if self.ws:
            try: self.ws.send(json.dumps({"type": "unpair"}))
            except Exception: pass
        self.key = ""
        self.persist()
        self.key_label.config(text="Не привязано")
        self.set_status("Телефон отвязан", "#e0b15b")

    def new_pair(self):
        self.key = secrets.token_hex(16)
        self.key_label.config(text=self.key)
        self.persist()
        self.set_status("Создан новый ключ · введите его в телефоне", "#78c68b")
        messagebox.showinfo("Myroom", "Новый ключ создан. Введите его в Android-приложении.")

    def close(self):
        self.stop_event.set()
        try:
            if self.ws: self.ws.close()
        except Exception:
            pass
        self.root.destroy()

if __name__ == "__main__":
    root = tk.Tk()
    app = Myroom(root)
    root.mainloop()
