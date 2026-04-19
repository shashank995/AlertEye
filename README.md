# AI Detection System — Accident & Fire Alerts → Android

## Architecture

```
Camera / Video
      ↓
[detection/inference.py]  (YOLOv11 + optional GNN)
      ↓  POST /alert
[backend/server.py]       (Flask)
      ↓  Firebase Admin SDK
[Firebase Cloud Messaging]
      ↓  Push Notification
[Android App]             (Kotlin + FCM)
```

---

## 1 · Firebase Setup (Required)

1. Go to https://console.firebase.google.com and create a project.
2. **Service account key** → Project Settings → Service Accounts → Generate New Private Key.
   Save it as `backend/firebase_key.json`.
3. **Android app** → Project Settings → Your Apps → Add Android app.
   - Package name: `com.aidetect`
   - Download `google-services.json` → place it at `android/app/google-services.json`.

---

## 2 · Backend

```bash
cd backend
pip install -r requirements.txt
python server.py
```

Set `PORT` env var to change port (default 6000).

### Endpoints
| Method | URL | Purpose |
|--------|-----|---------|
| GET | /health | Server status |
| POST | /register | Register Android device token |
| POST | /alert | Trigger push alert |
| GET | /devices | List registered devices |

### /alert payload example
```json
{
  "type": "fire",
  "confidence": 0.91,
  "camera": "Parking-Lot-Cam-1",
  "location": "Building A",
  "timestamp": "2025-06-01T14:30:00"
}
```

---

## 3 · Detection Engine

```bash
cd detection
pip install -r requirements.txt

# Webcam
python inference.py --model best.pt --source 0 --camera "Cam-1" --api http://SERVER_IP:6000

# RTSP stream (headless)
python inference.py --model best.pt --source rtsp://user:pass@192.168.1.50/stream \
    --camera "Front-Gate" --api http://SERVER_IP:6000 --no-display

# With GNN
python inference.py --model best.pt --gnn gnn.pt --source 0
```

**Detectable classes** (must match your YOLO model labels):
`fire`, `flame`, `smoke`, `accident`, `crash`

---

## 4 · Android App

### Build
1. Open `android/` in Android Studio.
2. Place `google-services.json` in `android/app/`.
3. Build & run on your device.

### Usage
1. Launch the app.
2. Enter your backend server URL (e.g. `http://192.168.1.100:6000`).
3. Tap **Register This Device**.
4. Alerts appear as push notifications AND in the live log inside the app.

---

## 5 · Run Order

```
1. python backend/server.py
2. python detection/inference.py --model best.pt --source 0 --api http://127.0.0.1:6000
3. Launch Android app → Register
```

---

## Alert Severity Levels

| Incident | Severity |
|----------|----------|
| accident + fire together | CRITICAL |
| fire / flame / smoke | HIGH |
| accident / crash | HIGH |

---

## Cooldown & Tuning

Edit at the top of `inference.py`:
```python
ALERT_COOLDOWN  = 15    # seconds between repeated alerts for same incident
MIN_CONFIDENCE  = 0.50  # minimum detection confidence (0–1)
```

---

## Production Tips

- Run backend with `gunicorn`: `gunicorn -w 2 -b 0.0.0.0:6000 server:app`
- Store FCM tokens in a database (SQLite, Postgres) instead of in-memory `TOKENS` dict.
- Use HTTPS (nginx + certbot) for remote deployments.
- Multiple cameras: run one `inference.py` process per camera with a different `--camera` label.
