#!/usr/bin/env python3
# Copyright 2026 ISoledadSS
# SPDX-License-Identifier: Apache-2.0
"""Checks the low-latency SPS rewrite (H264.patchAnnexB) against FFmpeg.

For every stream: the decoded frames must be identical before and after the rewrite, every SPS
field before the VUI must be untouched, the VUI fields the encoder wrote must be kept, and the
result must declare max_num_reorder_frames = 0 and max_dec_frame_buffering = max(1, refs).

Needs ffmpeg/ffprobe with libx264 and a JDK. Run from anywhere: python3 tools/test_sps.py
"""
import os
import re
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PKG = "io/github/isoledadss/dualscreen/video"
LINE = re.compile(r"\]\s+\d+\s+([\w\[\]]+)\s+[01]+ = (-?\d+)\s*$")

checks = 0
failures = []


def check(cond, what):
    global checks
    checks += 1
    if not cond:
        failures.append(what)
        print("FALLA: " + what)


def run(cmd):
    return subprocess.run(cmd, check=True, capture_output=True, text=True)


def build(classes):
    run(["javac", "-nowarn", "-d", classes,
         os.path.join(ROOT, "src", PKG, "H264.java"),
         os.path.join(ROOT, "test", PKG, "SpsTool.java")])


def tool(classes, *args):
    return run(["java", "-cp", classes, "io.github.isoledadss.dualscreen.video.SpsTool"] + list(args)).stdout.strip()


def encode(path, x264, size="320x240", pix=None, extra=None, profile=None):
    cmd = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi",
           "-i", "testsrc2=size=%s:rate=30" % size, "-frames:v", "30"]
    if pix:
        cmd += ["-pix_fmt", pix]
    cmd += ["-c:v", "libx264"]
    if profile:
        cmd += ["-profile:v", profile]
    cmd += extra or []
    cmd += ["-x264-params", x264, "-f", "h264", "-y", path]
    run(cmd)


def frames(path):
    out = run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "h264", "-i", path,
               "-f", "framemd5", "-"]).stdout
    return [line.split(",")[-1].strip() for line in out.splitlines() if line and not line.startswith("#")]


def sps_list(path):
    """Every SPS FFmpeg parses in the file, as ordered (field, value) lists."""
    out = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "trace", "-f", "h264", "-i", path,
                          "-c", "copy", "-bsf:v", "trace_headers", "-f", "null", "-"],
                         capture_output=True, text=True).stderr
    result = []
    current = None
    for line in out.splitlines():
        if "trace_headers" not in line:
            continue
        if line.rstrip().endswith("Sequence Parameter Set"):
            current = []
            result.append(current)
            continue
        if line.rstrip().endswith("Parameter Set") or "Slice Header" in line or "nal_unit_type:" in line:
            current = None
            continue
        m = LINE.search(line)
        if m and current is not None:
            current.append((m.group(1), int(m.group(2))))
    return result


def split_at(fields, name):
    for i, (n, _) in enumerate(fields):
        if n == name:
            return fields[:i], fields[i:]
    return fields, []


def value(fields, name):
    for n, v in fields:
        if n == name:
            return v
    return None


def compare(label, before, after):
    """before: SPS fields of the input, after: of the patched output."""
    pre_b, vui_b = split_at(before, "vui_parameters_present_flag")
    pre_a, vui_a = split_at(after, "vui_parameters_present_flag")
    check(pre_b == pre_a, label + ": campos antes del VUI idénticos")
    refs = value(before, "max_num_ref_frames")
    check(value(after, "bitstream_restriction_flag") == 1, label + ": bitstream_restriction_flag = 1")
    check(value(after, "max_num_reorder_frames") == 0, label + ": max_num_reorder_frames = 0")
    check(value(after, "max_dec_frame_buffering") == max(1, refs),
          label + ": max_dec_frame_buffering = %d" % max(1, refs))
    if value(before, "vui_parameters_present_flag") == 1:
        kept_b, _ = split_at(vui_b, "bitstream_restriction_flag")
        kept_a, _ = split_at(vui_a, "bitstream_restriction_flag")
        check(kept_b == kept_a, label + ": campos del VUI del codificador conservados")
    else:
        check(value(after, "timing_info_present_flag") == 0 and value(after, "aspect_ratio_info_present_flag") == 0,
              label + ": VUI nuevo solo con la restricción")


CASES = [
    ("baseline", dict(x264="bframes=0:ref=1", profile="baseline")),
    ("main-3refs", dict(x264="bframes=0:ref=3", profile="main")),
    ("high-cqm", dict(x264="bframes=0:cqm=jvt", profile="high")),
    ("high-hrd", dict(x264="bframes=0:nal-hrd=vbr", profile="high",
                      extra=["-b:v", "500k", "-maxrate", "500k", "-bufsize", "250k"])),
    ("high444-cqm", dict(x264="bframes=0:cqm=jvt", profile="high444", pix="yuv444p")),
    ("high10", dict(x264="bframes=0", profile="high10", pix="yuv420p10le")),
    ("entrelazado", dict(x264="bframes=0:interlaced=1", profile="high", extra=["-flags", "+ildct+ilme"])),
    ("recorte-sar-color", dict(x264="bframes=0:chromaloc=2:sar=4/3", size="318x238",
                               extra=["-color_primaries", "bt709", "-color_trc", "bt709",
                                      "-colorspace", "bt709", "-color_range", "pc"])),
    ("cabeceras-repetidas", dict(x264="bframes=0:repeat-headers=1:keyint=10", profile="high")),
    ("1120x840", dict(x264="bframes=0:ref=1", size="1120x840", profile="high")),
]


def main():
    with tempfile.TemporaryDirectory() as tmp:
        classes = os.path.join(tmp, "classes")
        os.mkdir(classes)
        build(classes)
        for name, opts in CASES:
            src = os.path.join(tmp, name + ".h264")
            encode(src, **opts)
            reference = frames(src)
            check(len(reference) == 30, name + ": 30 cuadros de referencia")
            # x264 already writes restrictions: the app must leave such a stream alone.
            check(tool(classes, "patch", src, src + ".p") == "sin cambios", name + ": con restricción no se toca")
            for variant in ("strip-restriction", "strip-vui"):
                stripped = src + "." + variant
                tool(classes, variant, src, stripped)
                patched = stripped + ".p"
                out = tool(classes, "patch", stripped, patched)
                label = name + "/" + variant
                check(out == "corregido", label + ": se corrige")
                check(frames(stripped) == reference, label + ": quitar el VUI no cambia la imagen")
                check(frames(patched) == reference, label + ": la corrección no cambia la imagen")
                before = sps_list(stripped)
                after = sps_list(patched)
                check(len(before) > 0 and len(before) == len(after), label + ": mismo número de SPS (%d)" % len(after))
                for b, a in zip(before, after):
                    compare(label, b, a)
                again = patched + ".2"
                check(tool(classes, "patch", patched, again) == "sin cambios", label + ": idempotente")
            if name == "cabeceras-repetidas":
                check(len(sps_list(src)) >= 3, name + ": varios SPS dentro del video")

        poc1 = os.path.join(tmp, "poc1.h264")
        tool(classes, "synth-poc1", poc1)
        tool(classes, "patch", poc1, poc1 + ".p")
        before = sps_list(poc1)
        after = sps_list(poc1 + ".p")
        check(len(before) == 1 and value(before[0], "pic_order_cnt_type") == 1, "poc1: FFmpeg lee el SPS sintético")
        if before and after:
            compare("poc1", before[0], after[0])

    print("%s: %d comprobaciones" % ("FALLAS: %d" % len(failures) if failures else "OK", checks))
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
