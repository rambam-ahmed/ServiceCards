#!/bin/sh
# Generates the test clips: colour bars with a running counter and a tone.
D=${1:-/tmp/media}; mkdir -p $D; cd $D
SRC="-f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440 -t 60 -c:v libx264 -preset veryfast -profile:v baseline -pix_fmt yuv420p -g 50 -c:a aac -ac 2"
ffmpeg -loglevel error -y $SRC -movflags +faststart movie.mp4
ffmpeg -loglevel error -y -i movie.mp4 -c copy -f mpegts live.ts
ffmpeg -loglevel error -y -i movie.mp4 -c copy -hls_time 4 -hls_list_size 0 -hls_segment_filename 'seg%d.ts' hls.m3u8
ffmpeg -loglevel error -y -f lavfi -i color=c=teal:size=200x200 -frames:v 1 logo.png
