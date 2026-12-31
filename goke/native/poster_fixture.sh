#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../src/test/resources"
ffmpeg -v error -f lavfi -i color=c=red:size=3840x2160:rate=22 \
    -frames:v 5 -pix_fmt yuv420p -c:v libx265 -preset ultrafast -tune zerolatency \
    -x265-params pools=none:info=0:log-level=error -f mpegts -y red-hevc.ts
ffmpeg -v error -f lavfi -i color=c=red:size=1920x1080:rate=25 \
    -frames:v 5 -pix_fmt yuv420p -c:v libx264 -preset ultrafast \
    -threads 2 -f mpegts -y red-h264.ts
