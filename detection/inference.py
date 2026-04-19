import cv2
import time
import argparse
import os
import re
import base64
import requests
import logging
from pathlib import Path
from datetime import datetime
from ultralytics import YOLO

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
log = logging.getLogger(__name__)

# ── Configuration ──────────────────────────────────────────────────────────
DEFAULT_API    = os.environ.get("BACKEND_API_URL", "http://127.0.0.1:8000")
ALERT_COOLDOWN = 15   # Seconds between alerts for the same incident type
MIN_CONFIDENCE = float(os.environ.get("MIN_CONFIDENCE", "0.50"))
DISPLAY        = True
INCIDENT_FRAMES_DIR = Path(os.environ.get("INCIDENT_FRAMES_DIR", "incident_frames"))
ALERT_INCLUDE_IMAGE_BASE64 = os.environ.get("ALERT_INCLUDE_IMAGE_BASE64", "1") == "1"

# Model Paths
FIRE_MODEL_PATH     = "Fire-Smoke-Detection-Yolov11-2/runs/detect/train3/weights/best.pt"
ACCIDENT_MODEL_PATH = "Accident-detection-model-2/runs/detect/train/weights/best.pt"

# Class Definitions
FIRE_CLASSES     = {"fire", "smoke", "flame"}
ACCIDENT_CLASSES = {"accident", "crash", "collision"}

BOX_COLOR = {
    "fire":      (0,  80, 255),
    "smoke":     (100, 100,  0),
    "flame":     (0, 140, 255),
    "accident":  (0,   0, 255),
    "crash":     (0,   0, 200),
    "collision": (50,   0, 200),
}


def select_source():
    print("\n" + "="*50)
    print("   AI Detection System - Source Selection")
    print("="*50)
    print("  [1] Laptop / Built-in Camera  (index 0)")
    print("  [2] External USB Camera       (index 1)")
    print("  [3] Video File                (enter path)")
    print("  [4] IP / RTSP Camera          (enter URL)")
    print("="*50)
    while True:
        choice = input("  Select option [1-4]: ").strip()
        if choice == "1":
            return "0", "Laptop-Cam"
        elif choice == "2":
            return "1", "USB-Cam"
        elif choice == "3":
            path = input("  Enter video file path: ").strip()
            if not path: continue
            name = path.split("/")[-1].split("\\")[-1]
            return path, f"Video-{name}"
        elif choice == "4":
            url = input("  Enter RTSP/IP camera URL: ").strip()
            if not url: continue
            label = input("  Enter camera label: ").strip() or "IP-Cam"
            return url, label
        else:
            print("  Invalid choice.")

def _safe_slug(text):
    cleaned = re.sub(r"[^A-Za-z0-9._-]+", "_", text).strip("_")
    return cleaned or "camera"

def save_incident_frame(frame, incident, camera, frame_count):
    INCIDENT_FRAMES_DIR.mkdir(parents=True, exist_ok=True)
    stamp = datetime.utcnow().strftime("%Y%m%dT%H%M%S_%fZ")
    filename = f"{stamp}_{_safe_slug(camera)}_{incident}_f{frame_count}.jpg"
    output_path = INCIDENT_FRAMES_DIR / filename

    ok, encoded = cv2.imencode(".jpg", frame, [int(cv2.IMWRITE_JPEG_QUALITY), 90])
    if not ok:
        raise RuntimeError("Failed to encode incident frame as JPG")

    jpg_bytes = encoded.tobytes()
    output_path.write_bytes(jpg_bytes)

    image_info = {
        "image_filename": filename,
        "image_path": str(output_path.resolve()),
    }
    if ALERT_INCLUDE_IMAGE_BASE64:
        image_info["image_base64"] = base64.b64encode(jpg_bytes).decode("ascii")
    return image_info

def send_alert(api_url, incident, confidence, camera, image_info=None):
    """
    Triggers the Backend. 
    The Backend will handle both Firebase Push and Twilio SMS.
    """
    payload = {
        "type":       incident,
        "confidence": round(confidence, 3),
        "camera":     camera,
        "timestamp":  datetime.utcnow().isoformat(),
        "location":   f"Zone: {camera}"  # This text appears in the SMS
    }
    if image_info:
        payload.update(image_info)
    try:
        # Increased timeout to 5s to allow backend time to contact SMS gateway
        r = requests.post(f"{api_url}/alert", json=payload, timeout=10)
        if 200 <= r.status_code < 300:
            try:
                res = r.json()
            except ValueError:
                res = {}
            log.info(
                f"✅ ALERT PROCESSED | Incident: {incident} | Image: {payload.get('image_filename', 'none')} "
                f"| SMS: {res.get('sms_sent')} | FCM: {res.get('fcm_sent')}"
            )
        else:
            log.warning(f"⚠️ Backend Error: {r.status_code} | Body: {r.text[:200]}")
    except requests.exceptions.ConnectionError:
        log.error("❌ Backend Offline - SMS/FCM not sent.")
    except Exception as e:
        log.error(f"❌ Alert error: {e}")

def run_model(model, frame):
    detections = []
    results = model(frame, verbose=False)
    for box in results[0].boxes:
        conf = float(box.conf[0])
        name = model.names[int(box.cls[0])].lower()
        if conf < MIN_CONFIDENCE:
            continue
        x1, y1, x2, y2 = map(int, box.xyxy[0])
        detections.append({"name": name, "conf": conf, "box": (x1, y1, x2, y2)})
    return detections

def classify_incident(detections):
    """
    Determines the priority incident type to send to the backend.
    """
    if not detections:
        return "", 0.0
    
    has_fire     = any(d["name"] in FIRE_CLASSES for d in detections)
    has_accident = any(d["name"] in ACCIDENT_CLASSES for d in detections)
    max_conf     = max(d["conf"] for d in detections)
    
    # Logic matches Backend severity check
    if has_fire and has_accident:
        return "accident+fire", max_conf
    if has_fire:
        return "fire", max_conf
    if has_accident:
        return "accident", max_conf
    
    return detections[0]["name"], max_conf

def draw(frame, detections, incident, camera, frame_count):
    for d in detections:
        x1, y1, x2, y2 = d["box"]
        color = BOX_COLOR.get(d["name"], (0, 255, 0))
        cv2.rectangle(frame, (x1, y1), (x2, y2), color, 2)
        cv2.putText(frame, f"{d['name']} {int(d['conf']*100)}%",
                    (x1, y1 - 8), cv2.FONT_HERSHEY_SIMPLEX, 0.6, color, 2)
    
    # UI Overlay
    text  = f"ALERT: {incident.upper()}" if incident else "Monitoring..."
    color = (0, 0, 255) if incident else (0, 200, 0)
    cv2.putText(frame, text, (10, 40), cv2.FONT_HERSHEY_SIMPLEX, 1.0, color, 2)
    cv2.putText(frame, f"Cam: {camera}  Frame: {frame_count}",
                (10, frame.shape[0] - 12), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (200, 200, 200), 1)

def run(source, fire_model, accident_model, api_url, camera):
    cap_source = int(source) if source.isdigit() else source
    cap = cv2.VideoCapture(cap_source)
    
    if not cap.isOpened():
        log.error(f"Cannot open source: {source}")
        return

    last_alert, frame_count = {}, 0
    log.info(f"Detection started on '{camera}'. Press ESC to quit.")
    
    while True:
        ret, frame = cap.read()
        if not ret: break
        
        frame_count += 1
        
        # Run both models
        all_dets = run_model(fire_model, frame) + run_model(accident_model, frame)
        
        # Determine incident type
        incident, confidence = classify_incident(all_dets)
        
        if incident:
            now = time.time()
            # Prevent spamming SMS/Notifications every frame
            if now - last_alert.get(incident, 0) > ALERT_COOLDOWN:
                image_info = None
                try:
                    # Save the exact annotated frame that triggered this alert.
                    alert_frame = frame.copy()
                    draw(alert_frame, all_dets, incident, camera, frame_count)
                    image_info = save_incident_frame(alert_frame, incident, camera, frame_count)
                except Exception as e:
                    log.warning(f"⚠️ Could not save incident frame image: {e}")
                send_alert(api_url, incident, confidence, camera, image_info=image_info)
                last_alert[incident] = now
        
        draw(frame, all_dets, incident, camera, frame_count)
        
        if DISPLAY:
            cv2.imshow("AI Detection (SMS + Firebase)", frame)
            if cv2.waitKey(1) == 27: # ESC key
                break
                
    cap.release()
    cv2.destroyAllWindows()

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--fire-model",     default=FIRE_MODEL_PATH)
    ap.add_argument("--accident-model", default=ACCIDENT_MODEL_PATH)
    ap.add_argument("--api",            default=DEFAULT_API)
    ap.add_argument("--no-display",     action="store_true")
    a = ap.parse_args()

    if a.no_display: DISPLAY = False

    source, camera_label = select_source()

    log.info("Loading YOLO Models...")
    f_model = YOLO(a.fire_model)
    a_model = YOLO(a.accident_model)
    
    run(source, f_model, a_model, a.api, camera_label)