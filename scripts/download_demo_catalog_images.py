"""Download/copy the selected licensed catalog illustrations.

Images are committed so CI and the shop never need runtime access to providers.
Re-run only when replacing missing assets; existing images are left untouched.
"""

import hashlib
from pathlib import Path
import shutil
import urllib.request

from demo_catalog_images import PHOTOS, filename, source_url

ROOT = Path(__file__).resolve().parents[1]
DESTINATION = ROOT / "frontend/public/images/catalog"


def fetch(url, name):
    request = urllib.request.Request(url, headers={"User-Agent": "NhaFurnitureDemo/1.0 (student project)"})
    with urllib.request.urlopen(request, timeout=30) as response:
        data = response.read()
    if not data.startswith(b"\xff\xd8") or len(data) < 5000:
        raise RuntimeError(f"Invalid image for {name}")
    return data


def main():
    DESTINATION.mkdir(parents=True, exist_ok=True)
    seen = set()
    for family, photos in enumerate(PHOTOS, start=1):
        for style, photo in enumerate(photos, start=1):
            target = DESTINATION / filename(family, style)
            provider, identifier, _ = photo
            if not target.exists():
                if provider == "project":
                    shutil.copyfile(ROOT / "frontend/public/images" / identifier, target)
                else:
                    target.write_bytes(fetch(source_url(photo), target.name))
            data = target.read_bytes()
            if not data.startswith(b"\xff\xd8"):
                raise RuntimeError(f"Not JPEG: {target.name}")
            # Listing pages load catalog/thumbs; Pexels serves the 384x480 crop directly.
            thumb = DESTINATION / "thumbs" / filename(family, style)
            if provider == "pexels" and not thumb.exists():
                thumb.parent.mkdir(parents=True, exist_ok=True)
                thumb.write_bytes(fetch(source_url(photo).replace("w=960&h=720", "w=384&h=480"), thumb.name))
            if not thumb.exists():
                raise RuntimeError(f"Missing thumbnail: {thumb.name}")
            digest = hashlib.sha256(data).hexdigest()
            if digest in seen:
                raise RuntimeError(f"Duplicate photo: {target.name}")
            seen.add(digest)
            print(target.name, provider, len(data), flush=True)
    print(f"Verified {len(seen)} distinct JPEGs.")


if __name__ == "__main__":
    main()
