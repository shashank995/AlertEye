from flask import Flask, request, jsonify, send_from_directory, url_for
import firebase_admin
from firebase_admin import credentials, messaging
from datetime import datetime
import logging
import os
import json
import base64
import binascii
import uuid
from concurrent.futures import ThreadPoolExecutor
from dotenv import load_dotenv
from twilio.rest import Client
import geocoder
import socket
from werkzeug.utils import secure_filename

load_dotenv()

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
log = logging.getLogger(__name__)

app = Flask(__name__)
SERVER_HOST = os.getenv("SERVER_HOST", "0.0.0.0")
SERVER_PORT = int(os.getenv("SERVER_PORT", "8000"))
PUBLIC_BASE_URL = os.getenv("PUBLIC_BASE_URL", "").strip().rstrip("/")

# ── Firebase Init ────────────────────────────────────────────────────────────
FIREBASE_KEY = os.getenv("FIREBASE_KEY_PATH") or os.getenv("GOOGLE_APPLICATION_CREDENTIALS")
FIREBASE_READY = False

if not FIREBASE_KEY and os.path.exists("firebase_key.json"):
    FIREBASE_KEY = "firebase_key.json"
    log.warning("FIREBASE_KEY_PATH not set; using local firebase_key.json for development")

if FIREBASE_KEY:
    try:
        cred = credentials.Certificate(FIREBASE_KEY)
        firebase_admin.initialize_app(cred)
        FIREBASE_READY = True
    except Exception as e:
        log.error(f"Firebase Init Failed: {e}")
else:
    log.error("Firebase Init Failed: set FIREBASE_KEY_PATH or GOOGLE_APPLICATION_CREDENTIALS to a service account JSON file")

# ── Twilio Init ──────────────────────────────────────────────────────────────
TWILIO_SID = os.getenv("TWILIO_ACCOUNT_SID")
TWILIO_AUTH = os.getenv("TWILIO_AUTH_TOKEN")
TWILIO_SERVICE_SID = os.getenv("TWILIO_SERVICE_SID")
ALERT_RECIPIENT = os.getenv("USER_PHONE_NUMBER")

twilio_client = Client(TWILIO_SID, TWILIO_AUTH) if TWILIO_SID and TWILIO_AUTH else None
if not twilio_client:
    log.warning("Twilio is not fully configured; SMS alerts will be skipped until env vars are set.")

TOKENS: dict[str, dict] = {}
REGISTERED_DEVICES_FILE = os.getenv("REGISTERED_DEVICES_FILE", "registered_devices.json")
INCIDENT_FRAMES_DIR = os.getenv("INCIDENT_FRAMES_DIR", "incident_frames")

# ── Helpers ───────────────────────────────────────────────────────────────────

def send_emergency_sms(incident, camera):
    """
    CRITICAL FIX: Shortened to avoid Error 30044 (Trial Message Length Exceeded).
    Twilio trial prepends ~40 chars, leaving us very little room.
    """
    try:
        if not twilio_client or not TWILIO_SERVICE_SID or not ALERT_RECIPIENT:
            log.error("Twilio is not configured for SMS delivery")
            return False

        # We strip everything except the bare essentials
        # Example output: "🚨 FIRE! Cam: Entrance"
        message_body = f"🚨 {incident.upper()}! Cam: {camera[:15]}"
        
        message = twilio_client.messages.create(
            messaging_service_sid=TWILIO_SERVICE_SID,
            body=message_body,
            to=ALERT_RECIPIENT
        )
        log.info(f"SMS Sent: {message.sid}")
        return True
    except Exception as e:
        log.error(f"Twilio SMS Error: {e}")
        return False


def load_registered_tokens():
    global TOKENS
    try:
        if os.path.exists(REGISTERED_DEVICES_FILE):
            with open(REGISTERED_DEVICES_FILE, "r", encoding="utf-8") as f:
                data = json.load(f)
            if isinstance(data, dict):
                TOKENS = data
            else:
                TOKENS = {}
        else:
            TOKENS = {}
    except Exception as e:
        log.error(f"Failed to load registered tokens: {e}")
        TOKENS = {}


def save_registered_tokens():
    try:
        with open(REGISTERED_DEVICES_FILE, "w", encoding="utf-8") as f:
            json.dump(TOKENS, f, indent=2)
    except Exception as e:
        log.error(f"Failed to save registered tokens: {e}")


def get_server_location():
    try:
        g = geocoder.ip("me")
        if g and g.ok and g.latlng and len(g.latlng) == 2:
            lat, lng = g.latlng
            return {"lat": str(lat), "lng": str(lng)}
    except Exception as e:
        log.error(f"Geocoder lookup failed: {e}")
    return None


def get_local_ip():
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.connect(("8.8.8.8", 80))
            return sock.getsockname()[0]
    except Exception:
        return None


def save_incident_frame(frame_base64, incident, camera):
    if not frame_base64:
        return None

    try:
        os.makedirs(INCIDENT_FRAMES_DIR, exist_ok=True)

        normalized = str(frame_base64).strip()
        if normalized.startswith("data:image") and "," in normalized:
            normalized = normalized.split(",", 1)[1]

        image_bytes = base64.b64decode(normalized, validate=True)

        # Simple JPEG signature check to avoid storing invalid payloads.
        if not image_bytes.startswith(b"\xff\xd8\xff"):
            log.warning("Incoming frame payload is not a valid JPG")
            return None

        ts = datetime.utcnow().strftime("%Y%m%d_%H%M%S")
        incident_part = secure_filename(incident.lower())[:30] or "incident"
        camera_part = secure_filename(camera.lower())[:30] or "camera"
        unique_part = uuid.uuid4().hex[:8]
        filename = f"{ts}_{incident_part}_{camera_part}_{unique_part}.jpg"

        file_path = os.path.join(INCIDENT_FRAMES_DIR, filename)
        with open(file_path, "wb") as f:
            f.write(image_bytes)

        return filename
    except (binascii.Error, ValueError):
        log.error("Invalid base64 data received for incident frame")
        return None
    except Exception as e:
        log.error(f"Failed to store incident frame: {e}")
        return None


def build_image_urls(frame_filename):
    if not frame_filename:
        return None, None

    relative_path = f"incident-images/{frame_filename}"
    public_url = f"{PUBLIC_BASE_URL}/{relative_path}" if PUBLIC_BASE_URL else None
    return relative_path, public_url


def send_fcm_alert(title, body, data_payload=None, image_url=None):
    if not FIREBASE_READY:
        log.error("Firebase is not configured for FCM delivery")
        return {
            "delivered": 0,
            "failed": 0,
            "registered_tokens": len(TOKENS)
        }

    sent = 0
    failed = 0
    invalid_tokens = []

    for token in list(TOKENS.keys()):
        msg = messaging.Message(
            notification=messaging.Notification(title=title, body=body, image=image_url),
            data=data_payload or {},
            token=token
        )
        try:
            messaging.send(msg)
            sent += 1
        except Exception as e:
            failed += 1
            log.error(f"FCM send failed for token ending ...{token[-6:]}: {e}")
            error_text = str(e).lower()
            if "registration-token-not-registered" in error_text or "invalid registration token" in error_text:
                invalid_tokens.append(token)

    if invalid_tokens:
        for token in invalid_tokens:
            TOKENS.pop(token, None)
        save_registered_tokens()

    return {
        "delivered": sent,
        "failed": failed,
        "registered_tokens": len(TOKENS)
    }


load_registered_tokens()

# ── Routes ───────────────────────────────────────────────────────────────────

@app.route("/", methods=["GET"])
def index():
    local_ip = get_local_ip()
    return jsonify({
        "status": "running",
        "health": "/health",
        "register": "/register",
        "alert": "/alert",
        "server": {
            "host": SERVER_HOST,
            "port": SERVER_PORT,
            "local_ip": local_ip,
        },
    })


@app.route("/health", methods=["GET"])
def health():
    return jsonify({"status": "ok"})


@app.route("/incident-images/<path:filename>", methods=["GET"])
def get_incident_image(filename):
    return send_from_directory(INCIDENT_FRAMES_DIR, filename)

@app.route("/alert", methods=["POST"])
def alert():
    data = request.get_json(silent=True) or {}

    incident   = data.get("type", "Alert").upper()
    confidence = float(data.get("confidence", 0.0))
    camera     = data.get("camera", "Cam1")
    frame_base64 = (
        data.get("frame_jpg")
        or data.get("frame_base64")
        or data.get("image_base64")
        or data.get("frame")
    )

    frame_filename = save_incident_frame(frame_base64, incident, camera)
    image_relative_url, image_public_url = build_image_urls(frame_filename)

    # Build channel payloads once and dispatch both channels in parallel.
    sms_incident = incident
    sms_camera = camera
    title = f"🚨 {incident} DETECTED"
    body = f"Confidence: {int(confidence * 100)}% | 📷 {camera}"
    location = get_server_location()

    fcm_data = {
        "type": incident,
        "confidence": str(confidence),
        "camera": camera,
        "timestamp": data.get("timestamp") or datetime.utcnow().isoformat(),
    }
    if image_relative_url:
        # Android app resolves relative paths using the configured server_url.
        fcm_data["image_url"] = image_relative_url
    if image_public_url:
        # Keep an absolute URL available for clients that can consume it directly.
        fcm_data["image_public_url"] = image_public_url
    if location:
        # Android currently reads latitude/longitude keys.
        fcm_data["latitude"] = location.get("lat", "")
        fcm_data["longitude"] = location.get("lng", "")

    with ThreadPoolExecutor(max_workers=2) as executor:
        sms_future = executor.submit(send_emergency_sms, sms_incident, sms_camera)
        fcm_future = executor.submit(send_fcm_alert, title, body, fcm_data, image_public_url)
        sms_success = sms_future.result()
        fcm_result = fcm_future.result()

    return jsonify({
        "status": "processed",
        "sms_sent": sms_success,
        "fcm_delivered": fcm_result["delivered"],
        "fcm_failed": fcm_result["failed"],
        "fcm_registered_tokens": fcm_result["registered_tokens"],
        "location": location,
        "image": {
            "available": bool(frame_filename),
            "filename": frame_filename,
            "url": image_public_url,
            "relative_url": image_relative_url
        }
    })

@app.route("/register", methods=["POST"])
def register():
    data = request.get_json(silent=True) or {}
    token = data.get("token", "").strip()
    if token:
        TOKENS[token] = {"registered_at": datetime.utcnow().isoformat()}
        save_registered_tokens()
    return jsonify({"status": "registered"})

if __name__ == "__main__":
    local_ip = get_local_ip()
    if local_ip:
        log.info(f"Server reachable at http://{local_ip}:{SERVER_PORT}")
    app.run(host=SERVER_HOST, port=SERVER_PORT, debug=False, threaded=True)