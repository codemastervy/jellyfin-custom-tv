#!/usr/bin/env python3
"""Measure where Live TV channel start time goes on a Jellyfin server.

For each channel it times, on the normal Jellyfin path (what the TV app does today):
  1. POST /Items/{id}/PlaybackInfo with AutoOpenLiveStream (opens the live stream, probes)
  2. GET the HLS master playlist from the server (starts ffmpeg remux/transcode)
  3. wait until the server's variant playlist lists a segment, then download it
and, on the direct path (what Home Media TV direct play does):
  4. GET the channel's own HLS URL from the CDN: master -> variant -> first segment

Each server stream is closed afterwards. Nothing is changed on the server.

Usage:
  python3 measure_channel_start.py --server http://your-server:8096 --api-key-file ~/.homemedia-api-key \
      [--user-id USERID] [--channels 1,101,5000] [--repeat 2] [--m3u /path/to/tv.m3u]

--m3u (optional) is used to find the direct CDN URL + #EXTVLCOPT headers for step 4.
Results are printed as a table and written to measure-results.json.
"""
import argparse
import json
import os
import re
import ssl
import sys
import time
import urllib.parse
import urllib.request
import uuid

UA = "Mozilla/5.0 (Linux; Android 12; TV) HomeMediaTV-measure"
CTX = ssl.create_default_context()
try:
	import certifi  # type: ignore

	CTX = ssl.create_default_context(cafile=certifi.where())
except Exception:
	pass

DEVICE_PROFILE = {
	"Name": "HomeMediaTV-measure",
	"MaxStreamingBitrate": 40_000_000,
	"DirectPlayProfiles": [{"Container": "ts,mp4,mkv", "Type": "Video", "VideoCodec": "h264,hevc", "AudioCodec": "aac,ac3,eac3,mp3"}],
	"TranscodingProfiles": [{
		"Container": "ts", "Type": "Video", "Protocol": "hls", "Context": "Streaming",
		"VideoCodec": "h264,hevc", "AudioCodec": "aac,ac3,eac3,mp3", "BreakOnNonKeyFrames": True, "MinSegments": 1,
	}],
	"CodecProfiles": [], "SubtitleProfiles": [],
}


def http(method, url, headers=None, body=None, timeout=60):
	data = json.dumps(body).encode() if body is not None else None
	req = urllib.request.Request(url, data=data, method=method, headers={"User-Agent": UA, **(headers or {})})
	if data is not None:
		req.add_header("Content-Type", "application/json")
	with urllib.request.urlopen(req, timeout=timeout, context=CTX) as r:
		return r.status, r.read(), r.geturl()


def auth_header(key, device_id):
	return {"Authorization": f'MediaBrowser Client="HomeMediaTV-measure", Device="measure", DeviceId="{device_id}", Version="1", Token="{key}"'}


def resolve(base, ref):
	return urllib.parse.urljoin(base, ref)


def first_uri(playlist):
	for line in playlist.splitlines():
		line = line.strip()
		if line and not line.startswith("#"):
			return line
	return None


def parse_m3u(path):
	out = {}
	if not path:
		return out
	cur = None
	opts = {}
	for line in open(path, encoding="utf-8", errors="replace"):
		line = line.strip()
		if line.startswith("#EXTINF"):
			m = re.search(r'tvg-chno="([^"]+)"', line)
			cur = m.group(1) if m else None
			opts = {}
		elif line.startswith("#EXTVLCOPT:"):
			m = re.match(r"#EXTVLCOPT:http-(user-agent|referrer)=(.*)", line)
			if m:
				opts["User-Agent" if m.group(1) == "user-agent" else "Referer"] = m.group(2)
		elif line and not line.startswith("#") and cur:
			out[cur] = (line, opts)
			cur = None
	return out


def measure_server(server, key, user_id, channel, device_id):
	h = auth_header(key, device_id)
	t0 = time.monotonic()
	result = {"channel": channel["Number"], "name": channel["Name"]}
	_, body, _ = http("POST", f"{server}/Items/{channel['Id']}/PlaybackInfo?UserId={user_id}&AutoOpenLiveStream=true&MaxStreamingBitrate=40000000",
		h, {"DeviceProfile": DEVICE_PROFILE, "AutoOpenLiveStream": True, "UserId": user_id})
	info = json.loads(body)
	result["playbackInfo_s"] = round(time.monotonic() - t0, 2)
	src = info["MediaSources"][0]
	live_id = src.get("LiveStreamId")
	play_session = info.get("PlaySessionId")
	url = src.get("TranscodingUrl")
	try:
		if not url:
			result["note"] = "no transcoding url (direct play)"
			return result
		master_url = f"{server}{url}" if url.startswith("/") else url
		_, master, final = http("GET", master_url, h, timeout=90)
		result["master_s"] = round(time.monotonic() - t0, 2)
		variant_url = resolve(final, first_uri(master.decode()))
		seg = None
		deadline = time.monotonic() + 90
		while time.monotonic() < deadline:
			_, variant, vfinal = http("GET", variant_url, h, timeout=90)
			seg = first_uri(variant.decode())
			if seg:
				break
			time.sleep(0.2)
		result["variant_s"] = round(time.monotonic() - t0, 2)
		if seg:
			_, data, _ = http("GET", resolve(vfinal, seg), h, timeout=90)
			result["first_segment_s"] = round(time.monotonic() - t0, 2)
			result["segment_bytes"] = len(data)
	finally:
		if live_id:
			try:
				http("POST", f"{server}/LiveTv/LiveStreams/Close?liveStreamId={live_id}", h)
			except Exception:
				pass
		try:
			http("DELETE", f"{server}/Videos/ActiveEncodings?deviceId={device_id}&playSessionId={play_session}", h)
		except Exception:
			pass
	return result


def measure_direct(url, headers):
	t0 = time.monotonic()
	r = {}
	_, master, final = http("GET", url, headers, timeout=20)
	r["direct_master_s"] = round(time.monotonic() - t0, 2)
	text = master.decode("utf-8", "replace")
	if "#EXT-X-STREAM-INF" in text:
		v = resolve(final, first_uri(text))
		_, var, final = http("GET", v, headers, timeout=20)
		text = var.decode("utf-8", "replace")
	r["direct_variant_s"] = round(time.monotonic() - t0, 2)
	segs = [l for l in text.splitlines() if l.strip() and not l.startswith("#")]
	if segs:
		# players start near the live edge: take the third-from-last segment
		_, data, _ = http("GET", resolve(final, segs[max(0, len(segs) - 3)]), headers, timeout=20)
		r["direct_first_segment_s"] = round(time.monotonic() - t0, 2)
	codecs = re.search(r'CODECS="([^"]+)"', master.decode("utf-8", "replace"))
	r["codecs"] = codecs.group(1) if codecs else None
	return r


def main():
	ap = argparse.ArgumentParser()
	ap.add_argument("--server", required=True)
	keys = ap.add_mutually_exclusive_group(required=True)
	keys.add_argument("--api-key-file", help="file holding the API key (keeps it out of shell history)")
	keys.add_argument("--api-key")
	ap.add_argument("--user-id")
	ap.add_argument("--channels", help="comma separated channel numbers (default: first 5)")
	ap.add_argument("--repeat", type=int, default=2, help="starts per channel (1st = cold, later = probe cached)")
	ap.add_argument("--m3u")
	ap.add_argument("--out", default="measure-results.json")
	a = ap.parse_args()
	if a.api_key_file:
		with open(os.path.expanduser(a.api_key_file), encoding="utf-8") as f:
			a.api_key = f.read().strip()
	server = a.server.rstrip("/")
	device_id = "measure-" + uuid.uuid4().hex[:8]
	h = auth_header(a.api_key, device_id)
	user_id = a.user_id
	if not user_id:
		_, body, _ = http("GET", f"{server}/Users", h)
		users = json.loads(body)
		user_id = next((u["Id"] for u in users if u.get("Policy", {}).get("IsAdministrator")), users[0]["Id"])
	_, body, _ = http("GET", f"{server}/LiveTv/Channels?UserId={user_id}&Limit=2000", h)
	channels = json.loads(body)["Items"]
	if a.channels:
		wanted = set(a.channels.split(","))
		channels = [c for c in channels if c.get("Number") in wanted]
	else:
		channels = channels[:5]
	m3u = parse_m3u(a.m3u)
	rows = []
	for c in channels:
		for i in range(a.repeat):
			try:
				row = measure_server(server, a.api_key, user_id, c, device_id)
			except Exception as e:
				row = {"channel": c.get("Number"), "name": c["Name"], "error": str(e)}
			row["attempt"] = i + 1
			if c.get("Number") in m3u:
				try:
					row.update(measure_direct(*m3u[c["Number"]]))
				except Exception as e:
					row["direct_error"] = str(e)
			rows.append(row)
			print(json.dumps(row), flush=True)
			time.sleep(2)
	json.dump(rows, open(a.out, "w"), indent=2)
	print(f"\n{'ch':>6} {'try':>3} {'info':>6} {'master':>7} {'variant':>8} {'1st seg':>8} | {'direct':>7}")
	for r in rows:
		print(f"{str(r.get('channel')):>6} {r['attempt']:>3} {r.get('playbackInfo_s', '-'):>6} {r.get('master_s', '-'):>7} "
			f"{r.get('variant_s', '-'):>8} {r.get('first_segment_s', '-'):>8} | {r.get('direct_first_segment_s', '-'):>7}")


if __name__ == "__main__":
	sys.exit(main())
