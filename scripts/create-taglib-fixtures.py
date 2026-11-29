#!/usr/bin/env python3
"""Generate short TagLib prototype regression clips; needs ffmpeg, mutagen, Pillow."""
from pathlib import Path
from io import BytesIO
import subprocess
from PIL import Image
from mutagen.id3 import ID3, TIT2, TPE1, TPE2, TALB, TDRC, TRCK, TPOS, TCON, TCOM, APIC
from mutagen.flac import FLAC, Picture
assets = Path(__file__).resolve().parents[1] / 'app/src/androidTest/assets'
image = BytesIO()
Image.new('RGB', (48, 48), '#2c70a0').save(image, format='PNG')
for extension in ['mp3', 'flac']:
    file = assets / ('taglib-prototype.' + extension)
    subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-f', 'lavfi', '-i',
                    'sine=frequency=440:sample_rate=44100', '-t', '3.2', '-map_metadata', '-1',
                    *(['-c:a', 'libmp3lame', '-q:a', '4'] if extension == 'mp3' else ['-c:a', 'flac']),
                    str(file)], check=True)
    if extension == 'mp3':
        tags = ID3(file)
        for frame in [TIT2(encoding=3, text=['Café 日本 🎵']), TPE1(encoding=3, text=['Artist α', 'Artist β']),
                      TPE2(encoding=3, text=['Album artist']), TALB(encoding=3, text=['Native test']),
                      TDRC(encoding=3, text=['2004-06-15']), TRCK(encoding=3, text=['2/12']),
                      TPOS(encoding=3, text=['1/2']), TCON(encoding=3, text=['Rock', 'Jazz']),
                      TCOM(encoding=3, text=['Composer']), APIC(encoding=3, mime='image/png', type=3, data=image.getvalue())]:
            tags.add(frame)
        tags.save(file, v2_version=4)
    else:
        tags = FLAC(file)
        tags.update({'title': ['Café 日本 🎵'], 'artist': ['Artist α', 'Artist β'],
                     'albumartist': ['Album artist'], 'album': ['Native test'], 'date': ['2004-06-15'],
                     'tracknumber': ['2/12'], 'discnumber': ['1/2'], 'genre': ['Rock', 'Jazz'], 'composer': ['Composer']})
        cover = Picture(); cover.type = 3; cover.mime = 'image/png'; cover.data = image.getvalue()
        tags.add_picture(cover); tags.save()
# Also exercise ID3v2.3's UTF-16 encoding and older year/date frames.
file = assets / 'taglib-prototype-v23.mp3'
file.write_bytes((assets / 'taglib-prototype.mp3').read_bytes())
tags = ID3(file); tags.update_to_v23(); tags.save(file, v2_version=3)
