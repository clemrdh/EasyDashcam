"""Generate one synthetic HEVC frame and signal its configuration out of band."""

import base64
import re
import subprocess
from pathlib import Path

out = Path(__file__).resolve().parent.parent / "src/test/resources"
out.mkdir(parents=True, exist_ok=True)
data = subprocess.check_output([
    "ffmpeg", "-v", "error", "-f", "lavfi", "-i", "color=c=red:size=1024x576:rate=22",
    "-frames:v", "1", "-pix_fmt", "yuv420p", "-c:v", "libx265", "-preset", "ultrafast",
    "-tune", "zerolatency", "-x265-params", "pools=none:info=0:log-level=error:bframes=0",
    "-f", "hevc", "-",
])
nals = re.split(b"\x00\x00\x00?\x01", data)[1:]
assert [n[0] >> 1 for n in nals[:3]] == [32, 33, 34]
assert 16 <= nals[-1][0] >> 1 <= 23
params = ";".join(
    "sprop-" + key + "=" + base64.b64encode(nal).decode("ascii")
    for key, nal in zip(["vps", "sps", "pps"], nals)
)
sdp = (
    "v=0\r\nm=video 0 RTP/AVP 98\r\na=control:trackID=0\r\n"
    "a=rtpmap:98 H265/90000\r\na=fmtp:98 " + params + "\r\n"
)
(out / "red.sdp").write_bytes(sdp.encode("ascii"))
(out / "red.idr").write_bytes(nals[-1])
