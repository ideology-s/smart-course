"""Encode the edited recording. Requires an actual picture track and narration."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess as sp

HERE = Path(__file__).resolve().parent
bundled = HERE.parents[1] / 'backend/target/task05/tools/imageio_ffmpeg/binaries'
ffmpeg = os.getenv('EXPERT_FFMPEG') or shutil.which('ffmpeg') or next(bundled.glob('ffmpeg*.exe'), None)


def inspect(path):
    if not ffmpeg:
        raise RuntimeError('请用 EXPERT_FFMPEG 指定 ffmpeg.exe')
    proc = sp.run([ffmpeg, '-hide_banner', '-i', path], capture_output=True)
    summary = proc.stderr.decode('utf8', 'replace')
    stamp = re.search(r'Duration: (\d+):(\d+):([\d.]+)', summary)
    if not stamp or 'Video:' not in summary or 'Audio:' not in summary:
        raise ValueError('需要含讲解音轨和画面的实录剪辑文件')
    h, m, sec = stamp.groups()
    return int(h) * 3600 + int(m) * 60 + float(sec), summary


def validate(path):
    duration, info = inspect(path)
    size = path.stat().st_size
    if (duration > 180 or size >= 50_000_000 or 'Video: h264' not in info
            or 'Audio: aac' not in info or path.suffix.lower() != '.mp4'):
        raise ValueError('请检查 MP4 格式、编码、时长和文件大小')
    print(f'格式 H.264 / AAC，时长 {duration:.2f} 秒，文件 {size / 1e6:.2f} MB')
    if not 170 <= duration <= 175:
        print('注意，时长偏离目标 170 至 175 秒。')


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('recording', type=Path)
    cli.add_argument('--check', action='store_true')
    cli.add_argument('--burned', action='store_true', help='剪辑已压制字幕，无需另附字幕轨')
    cli.add_argument('--out', type=Path, default=HERE / '同样是86分，下一节课讲什么.mp4')
    args = cli.parse_args()
    if args.check:
        return validate(args.recording)
    duration, _ = inspect(args.recording)
    if not 170 <= duration <= 175 or (not args.burned and duration < 174):
        raise ValueError('请先剪辑至目标时长。配套字幕全长 174 秒，不自动截断或拉伸。')
    if args.out.exists() or args.out.suffix.lower() != '.mp4':
        raise ValueError('请提供一个未使用的 .mp4 输出路径')
    subs = [] if args.burned else ['-i', HERE / '演示字幕.srt', '-map', '1:0', '-c:s', 'mov_text',
                                  '-metadata:s:s:0', 'language=zho', '-disposition:s:0', 'default']
    sp.run([ffmpeg, '-hide_banner', '-loglevel', 'error', '-n', '-i', args.recording, *subs[:2],
            '-map', '0:v:0', '-map', '0:a:0', *subs[2:], '-map_metadata', '-1', '-map_chapters', '-1',
            '-vf', 'scale=trunc(iw/2)*2:trunc(ih/2)*2', '-c:v','libx264', '-preset','medium',
            '-pix_fmt','yuv420p','-b:v','1900k','-maxrate','2040k','-bufsize','3800k',
            '-c:a','aac','-b:a','96k','-movflags','+faststart',args.out], check=True)
    validate(args.out)


if __name__ == '__main__':
    main()
