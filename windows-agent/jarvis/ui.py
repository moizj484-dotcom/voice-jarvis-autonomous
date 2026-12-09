import math
from PySide6.QtCore import Qt, QTimer, Signal, QPointF
from PySide6.QtGui import QPainter, QColor, QRadialGradient, QAction
from PySide6.QtWidgets import (QWidget, QApplication, QDialog, QVBoxLayout, QLabel, QLineEdit, QPushButton,
                               QComboBox, QSystemTrayIcon, QMenu, QFormLayout, QMessageBox)
from PySide6.QtGui import QIcon, QPixmap
from . import storage, builder, sync

COLORS = {"Idle": "#3b82f6", "Listening": "#22c55e", "Thinking": "#a855f7", "Executing": "#f59e0b", "Speaking": "#06b6d4"}


class Orb(QWidget):
    clicked = Signal()
    state_changed = Signal(str)
    level_changed = Signal(float)
    notify_requested = Signal(str, str)

    def __init__(self):
        super().__init__(None, Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint | Qt.Tool)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.resize(120, 120)
        self.state, self.level, self.phase = "Idle", 0.0, 0.0
        self.state_changed.connect(self._set_state)
        self.level_changed.connect(self._set_level)
        t = QTimer(self)
        t.timeout.connect(self._tick)
        t.start(33)
        scr = QApplication.primaryScreen().availableGeometry()
        self.move(scr.right() - 150, scr.bottom() - 150)
        self._drag = None

    def _set_state(self, s):
        self.state = s

    def _set_level(self, v):
        self.level = min(1.0, v * 25)

    def _tick(self):
        self.phase += 0.12
        self.level *= 0.92
        self.update()

    def paintEvent(self, _):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        c = QColor(COLORS.get(self.state, "#3b82f6"))
        cx = QPointF(self.width() / 2, self.height() / 2)
        pulse = 0.5 + 0.5 * math.sin(self.phase * (3 if self.state in ("Thinking", "Executing") else 1))
        r = 28 + 6 * pulse + (18 * self.level if self.state in ("Listening", "Speaking") else 0)
        g = QRadialGradient(cx, r * 1.8)
        glow = QColor(c); glow.setAlpha(110)
        g.setColorAt(0, glow); g.setColorAt(1, QColor(0, 0, 0, 0))
        p.setBrush(g); p.setPen(Qt.NoPen)
        p.drawEllipse(cx, r * 1.8, r * 1.8)
        core = QRadialGradient(cx, r)
        core.setColorAt(0, c.lighter(160)); core.setColorAt(1, c.darker(140))
        p.setBrush(core)
        p.drawEllipse(cx, r, r)

    def mousePressEvent(self, e):
        self._drag = e.globalPosition().toPoint() - self.frameGeometry().topLeft()
        self._moved = False

    def mouseMoveEvent(self, e):
        if self._drag is not None:
            self._moved = True
            self.move(e.globalPosition().toPoint() - self._drag)

    def mouseReleaseEvent(self, e):
        if not getattr(self, "_moved", False):
            self.clicked.emit()
        self._drag = None


class SettingsDialog(QDialog):
    def __init__(self, parent=None):
        super().__init__(parent)
        self.setWindowTitle("Voice Jarvis — Setup")
        self.setMinimumWidth(460)
        lay = QVBoxLayout(self)
        lay.addWidget(QLabel("<h2>Welcome to Voice Jarvis</h2>Paste your free Gemini API key "
                             "(get one at <a href='https://aistudio.google.com/apikey'>aistudio.google.com/apikey</a>). "
                             "It is encrypted and stored only on this PC."))
        form = QFormLayout()
        self.key = QLineEdit(); self.key.setEchoMode(QLineEdit.Password)
        self.key.setPlaceholderText("Saved" if storage.get_api_key() else "AIza...")
        form.addRow("Gemini API key", self.key)
        self.provider = QComboBox(); self.provider.addItems(["surge", "vercel"])
        self.provider.setCurrentText(storage.get_setting("deploy_provider", "surge"))
        form.addRow("Deploy with", self.provider)
        self.wake = QComboBox(); self.wake.addItems(["Wake word 'Jarvis'", "Always listen (no wake word)"])
        self.wake.setCurrentIndex(1 if storage.get_setting("always_listen") == "1" else 0)
        form.addRow("Listening", self.wake)
        lay.addLayout(form)
        lay.addWidget(QLabel(f"<b>Phone pairing code:</b> <span style='font-size:18px'>{storage.pairing_token()}</span> "
                             f"<br><b>PC IP address:</b> <code>{sync.local_ip()}</code> "
                             "(enter the pairing code — and IP if auto-discovery fails — in the Android app on the same Wi-Fi)"))
        login = QPushButton("One-click CLI login for deploy provider")
        login.clicked.connect(lambda: builder.login_helper(self.provider.currentText()))
        lay.addWidget(login)
        save = QPushButton("Save and start")
        save.clicked.connect(self._save)
        lay.addWidget(save)

    def _save(self):
        if self.key.text().strip():
            storage.set_api_key(self.key.text())
        if not storage.get_api_key():
            QMessageBox.warning(self, "Key needed", "Please paste your Gemini API key.")
            return
        storage.set_setting("deploy_provider", self.provider.currentText())
        storage.set_setting("always_listen", "1" if self.wake.currentIndex() == 1 else "0")
        self.accept()


def make_tray(app, orb, open_settings, quit_cb):
    pm = QPixmap(32, 32); pm.fill(QColor("#3b82f6"))
    tray = QSystemTrayIcon(QIcon(pm), app)
    orb.notify_requested.connect(lambda title, msg: tray.showMessage(title, msg, QSystemTrayIcon.Information, 4000))
    menu = QMenu()
    a = QAction("Settings"); a.triggered.connect(open_settings); menu.addAction(a)
    q = QAction("Quit"); q.triggered.connect(quit_cb); menu.addAction(q)
    tray.setContextMenu(menu)
    tray.show()
    return tray, menu
