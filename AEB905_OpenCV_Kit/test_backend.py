"""Test script for AEB905 FastAPI inference backend."""
import requests
from pathlib import Path
import time
import subprocess
import sys

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/aeb905'

def test_backend():
    print("Starting backend server process...")
    server_process = subprocess.Popen([sys.executable, str(BASE / 'backend_server.py')])
    time.sleep(15) # wait for model loading & server startup

    try:
        # Test health check
        res_health = requests.get("http://localhost:8000/health")
        print("Health check response:", res_health.json())

        # Test analyze endpoint with actual_display.jpg
        img_path = ASSETS / 'actual_display.jpg'
        with open(img_path, 'rb') as f:
            files = {'file': ('actual_display.jpg', f, 'image/jpeg')}
            print("Sending actual_display.jpg to FastAPI backend...")
            t0 = time.time()
            res = requests.post("http://localhost:8000/analyze", files=files)
            t1 = time.time()
            print(f"Response status: {res.status_code} (took {t1 - t0:.2f}s)")
            data = res.json()
            print(json.dumps({k: v for k, v in data.items() if k != 'findings'}, indent=2))
            print(f"Findings count: {len(data.get('findings', []))}")
    finally:
        print("Stopping backend server process...")
        server_process.terminate()
        server_process.wait()

if __name__ == '__main__':
    test_backend()
