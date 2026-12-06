"""
PhoneMic receiver for Windows.

Connects to the PhoneMic app and plays the phone's mic audio into
VB-Audio Virtual Cable ("CABLE Input"). Games and apps then pick
"CABLE Output" as their microphone.

Audio from the phone: raw PCM, 48000 Hz, mono, 16-bit little-endian.

Usage:
    python phonemic_receiver.py                      # USB (after adb forward)
    python phonemic_receiver.py --host 192.168.1.50  # Wi-Fi
    python phonemic_receiver.py --list               # show audio devices
"""

import argparse
import socket
import sys
import threading
import time

try:
    import sounddevice as sd
except ImportError:
    print("Missing package. Run:  pip install sounddevice")
    sys.exit(1)

SAMPLE_RATE = 48000
BYTES_PER_SAMPLE = 2
BYTES_PER_MS = SAMPLE_RATE * BYTES_PER_SAMPLE // 1000  # 96 bytes per ms

START_BUFFER_MS = 40   # wait for this much audio before playing
MAX_BUFFER_MS = 200    # if the buffer grows past this (lag building up)...
TRIM_TO_MS = 60        # ...throw away old audio down to this


class AudioBuffer:
    def __init__(self):
        self.data = bytearray()
        self.lock = threading.Lock()
        self.primed = False

    def add(self, chunk):
        with self.lock:
            self.data.extend(chunk)
            if len(self.data) > MAX_BUFFER_MS * BYTES_PER_MS:
                keep = TRIM_TO_MS * BYTES_PER_MS
                del self.data[:len(self.data) - keep]
            if not self.primed and len(self.data) >= START_BUFFER_MS * BYTES_PER_MS:
                self.primed = True

    def clear(self):
        with self.lock:
            self.data.clear()
            self.primed = False

    def fill(self, out):
        need = len(out)
        with self.lock:
            if not self.primed:
                out[:] = b"\x00" * need
                return
            have = min(need, len(self.data))
            if have:
                out[:have] = bytes(self.data[:have])
                del self.data[:have]
            if have < need:
                out[have:] = b"\x00" * (need - have)
                self.primed = False  # ran dry; re-buffer briefly


def list_devices():
    hostapis = sd.query_hostapis()
    for i, d in enumerate(sd.query_devices()):
        if d["max_output_channels"] > 0:
            api = hostapis[d["hostapi"]]["name"]
            print(f"[{i}] {d['name']}  ({api})")


def find_output_device(name):
    """Find an output device whose name contains `name`. Prefer MME (it resamples for us)."""
    hostapis = sd.query_hostapis()
    matches = []
    for i, d in enumerate(sd.query_devices()):
        if d["max_output_channels"] > 0 and name.lower() in d["name"].lower():
            matches.append((i, hostapis[d["hostapi"]]["name"]))
    if not matches:
        return None
    for i, api in matches:
        if "MME" in api:
            return i
    return matches[0][0]


def main():
    p = argparse.ArgumentParser(description="PhoneMic PC receiver")
    p.add_argument("--host", default="127.0.0.1",
                   help="Phone IP for Wi-Fi, or 127.0.0.1 for USB (default)")
    p.add_argument("--port", type=int, default=5555)
    p.add_argument("--device", default="CABLE Input",
                   help="Output device name (default: CABLE Input)")
    p.add_argument("--list", action="store_true", help="List output devices and exit")
    args = p.parse_args()

    if args.list:
        list_devices()
        return

    dev = find_output_device(args.device)
    if dev is None:
        print(f'Could not find an output device named "{args.device}".')
        print("Install VB-Audio Virtual Cable from https://vb-audio.com/Cable/ and restart,")
        print("or run with --list to see device names.")
        input("Press Enter to exit...")
        sys.exit(1)

    print(f"Sending phone audio to: {sd.query_devices(dev)['name']}")
    buf = AudioBuffer()

    def callback(outdata, frames, time_info, status):
        buf.fill(outdata)

    stream = sd.RawOutputStream(samplerate=SAMPLE_RATE, channels=1, dtype="int16",
                                device=dev, blocksize=480, latency="low",
                                callback=callback)
    stream.start()

    try:
        while True:
            try:
                print(f"Connecting to phone at {args.host}:{args.port} ...")
                with socket.create_connection((args.host, args.port), timeout=5) as s:
                    s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    s.settimeout(5)
                    print("Connected. Your phone is now the mic (CABLE Output). Ctrl+C to quit.")
                    buf.clear()
                    leftover = b""
                    while True:
                        chunk = s.recv(4096)
                        if not chunk:
                            raise ConnectionError("phone closed the connection")
                        chunk = leftover + chunk
                        # keep whole 16-bit samples only
                        if len(chunk) % 2:
                            leftover, chunk = chunk[-1:], chunk[:-1]
                        else:
                            leftover = b""
                        buf.add(chunk)
            except (OSError, ConnectionError) as e:
                buf.clear()
                print(f"Not connected ({e}). Is PhoneMic started on the phone? Retrying in 2s...")
                time.sleep(2)
    except KeyboardInterrupt:
        print("Bye.")
    finally:
        stream.stop()
        stream.close()


if __name__ == "__main__":
    main()
