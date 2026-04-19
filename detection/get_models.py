from huggingface_hub import hf_hub_download
from ultralytics import YOLO

# Fire model — download public weights
fire = hf_hub_download(
    repo_id="keremberke/yolov8s-fire-detection",
    filename="best.pt",
    local_dir="./models/fire"
)
print(f'Fire model: {fire}')

# Accident — use nano model as base (already downloaded by ultralytics)
acc = YOLO('yolov8n.pt')  # downloads ~6MB automatically
print('Accident model ready: yolov8n.pt')

print('Done! See Part 2 guide for run command.')

