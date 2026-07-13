#!/usr/bin/env bash
set -euo pipefail

asset="app/src/main/res/drawable/ic_app_logo.png"

if [[ ! -f "$asset" ]]; then
    printf '%s\n' "Missing logo asset: $asset" >&2
    exit 1
fi

python - "$asset" <<'PY'
import sys
from PIL import Image

asset = sys.argv[1]
image = Image.open(asset)
width, height = image.size

if image.mode != "RGBA":
    raise SystemExit(f"Expected RGBA, got {image.mode}")
if width <= height:
    raise SystemExit(f"Expected horizontal logo, got {width}x{height}")

aspect = width / height
if aspect < 1.7 or aspect > 4.0:
    raise SystemExit(f"Expected aspect ratio between 1.7 and 4.0, got {aspect:.2f}")

alpha_range = image.getchannel("A").getextrema()
if alpha_range != (0, 255):
    raise SystemExit(f"Expected transparent and opaque pixels, got alpha range {alpha_range}")

print(
    f"Validated {asset}: {width}x{height} RGBA, "
    f"aspect {aspect:.2f}, alpha range {alpha_range}"
)
PY
